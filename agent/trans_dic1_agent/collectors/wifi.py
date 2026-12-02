"""Capteur de qualité Wi-Fi (ADR 0062) : mesurer ce que vit un élève, depuis sa place.

Le boîtier se connecte au Wi-Fi avec son propre compte et chronomètre chaque étape : association à
la borne, adresse DHCP, résolution DNS, requête vers une cible (l'ENT), pings vers la passerelle.
Il ne voit que sa propre connexion : aucune donnée sur les autres clients n'est lue ni envoyée.

Les mesures (préfixe wifi.) passent par la file ordinaire de l'agent : pendant une panne du Wi-Fi,
elles attendent avec leur horodatage d'origine et partent au retour du réseau.
"""

import re
import socket
import subprocess
import time
import urllib.error
import urllib.parse
import urllib.request

from .common import value

# Étape en échec (wifi.fail.step) : « pas de signal » et « pas d'adresse » ne se corrigent pas pareil.
NONE, ASSOC, DHCP, DNS, HTTP = 0, 1, 2, 3, 4

CYCLE_TIMEOUT = 30.0
POLL = 0.5
HTTP_TIMEOUT = 10
HTTP_READ_LIMIT = 64 * 1024
COMMAND_TIMEOUT = 40

CONNECTED = re.compile(r"^Connected to ([0-9a-fA-F:]{17})", re.M)
SSID = re.compile(r"^\s*SSID:\s*(.+)$", re.M)
FREQ = re.compile(r"^\s*freq:\s*([0-9.]+)", re.M)
SIGNAL = re.compile(r"^\s*signal:\s*(-?\d+)\s*dBm", re.M)
BITRATE = re.compile(r"^\s*tx bitrate:\s*([0-9.]+)\s*MBit/s", re.M)
INET = re.compile(r"\binet\s+\d+\.\d+\.\d+\.\d+")
GATEWAY = re.compile(r"^default via (\S+)", re.M)
LOSS = re.compile(r"(\d+(?:\.\d+)?)% packet loss")
RTT = re.compile(r"= [0-9.]+/([0-9.]+)/")


def band_and_channel(freq_mhz):
    """Bande et canal d'une fréquence en MHz (2,4, 5 ou 6 GHz)."""
    freq = int(float(freq_mhz))
    if 2412 <= freq <= 2472:
        return "2.4GHz", (freq - 2407) // 5
    if freq == 2484:
        return "2.4GHz", 14
    if 5955 <= freq <= 7115:
        return "6GHz", (freq - 5950) // 5
    if 5000 <= freq < 5955:
        return "5GHz", (freq - 5000) // 5
    return None, None


def parse_link(text):
    """Association en cours lue dans « iw dev <carte> link », ou None si non associé."""
    found = CONNECTED.search(text or "")
    if not found:
        return None
    link = {"bssid": found.group(1).lower(), "ssid": None, "band": None, "channel": None}
    for pattern, name in ((SSID, "ssid"), (SIGNAL, "signal"), (BITRATE, "rate")):
        match = pattern.search(text)
        if match:
            link[name] = match.group(1).strip() if name == "ssid" else float(match.group(1))
    freq = FREQ.search(text)
    if freq:
        link["band"], link["channel"] = band_and_channel(freq.group(1))
    return link


def parse_ping(text):
    """(pertes en %, latence moyenne en ms ou None) d'une sortie de ping ; 100 % si illisible."""
    loss = LOSS.search(text or "")
    rtt = RTT.search(text or "")
    return (float(loss.group(1)) if loss else 100.0, float(rtt.group(1)) if rtt else None)


def _fetch(url, timeout):
    """Requête GET : toute réponse HTTP prouve que le réseau mène à la cible (même 401 ou 404)."""
    request = urllib.request.Request(url, headers={"User-Agent": "trans-dic1-wifi-sensor"})
    try:
        with urllib.request.urlopen(request, timeout=timeout) as response:
            response.read(HTTP_READ_LIMIT)
    except urllib.error.HTTPError as error:
        if error.code >= 500:
            raise OSError("la cible répond %d" % error.code)


class WifiProbe:
    """Une famille de mesures de l'agent, à son propre rythme (300 s par défaut)."""

    def __init__(
        self,
        interface="wlan0",
        target_url=None,
        gateway=None,
        every=300,
        full_cycle_every=3,
        reconnect_command=None,
        run=subprocess.run,
        resolve=socket.getaddrinfo,
        fetch=_fetch,
        monotonic=time.monotonic,
        sleep=time.sleep,
    ):
        self.interface = interface
        self.target_url = target_url or None
        self.gateway = gateway or None
        self.every = every
        self.full_cycle_every = full_cycle_every
        self.reconnect_command = list(reconnect_command or ["nmcli", "--wait", "0", "device", "reconnect", interface])
        self.run = run
        self.resolve = resolve
        self.fetch = fetch
        self.monotonic = monotonic
        self.sleep = sleep
        self.next_due = None
        self.runs = 0
        self.association = None

    # --- commandes -----------------------------------------------------------------------

    def _output(self, args):
        result = self.run(args, capture_output=True, text=True, timeout=COMMAND_TIMEOUT, check=False)
        return result.stdout or ""

    def _link(self):
        return parse_link(self._output(["iw", "dev", self.interface, "link"]))

    def _has_address(self):
        return bool(INET.search(self._output(["ip", "-4", "-o", "addr", "show", "dev", self.interface])))

    def _gateway(self):
        if self.gateway:
            return self.gateway
        found = GATEWAY.search(self._output(["ip", "route", "show", "default", "dev", self.interface]))
        return found.group(1) if found else None

    def _elapsed_ms(self, started):
        return (self.monotonic() - started) * 1000.0

    def _wait_for(self, condition, started):
        while self.monotonic() - started < CYCLE_TIMEOUT:
            if condition():
                return True
            self.sleep(POLL)
        return condition()

    # --- relevé ----------------------------------------------------------------------------

    def read(self, now):
        """Mesures wifi.* quand le relevé est dû, sinon rien (l'agent tourne plus souvent)."""
        tick = self.monotonic()
        if self.next_due is not None and tick < self.next_due:
            return []
        self.next_due = tick + self.every
        self.runs += 1
        full_cycle = self.full_cycle_every > 0 and (self.runs - 1) % self.full_cycle_every == 0
        return self._measure(now, full_cycle)

    def _measure(self, now, full_cycle):
        measures = []

        def add(key, number, unit):
            measures.append(value(key, number, unit, now))

        def finish(step):
            add("wifi.ok", 100 if step == NONE else 0, "state")
            add("wifi.fail.step", step, "state")
            return measures

        if full_cycle:
            started = self.monotonic()
            self.run(self.reconnect_command, capture_output=True, text=True, timeout=COMMAND_TIMEOUT, check=False)
            self.sleep(POLL)
            if not self._wait_for(lambda: self._link() is not None, started):
                self.association = None
                return finish(ASSOC)
            add("wifi.assoc.time", self._elapsed_ms(started), "ms")
            if not self._wait_for(self._has_address, started):
                self._record_link(add)
                return finish(DHCP)
            add("wifi.dhcp.time", self._elapsed_ms(started), "ms")
        if not self._record_link(add):
            return finish(ASSOC)
        if not full_cycle and not self._has_address():
            return finish(DHCP)
        self._ping_gateway(add)
        if self.target_url:
            host = urllib.parse.urlsplit(self.target_url).hostname
            started = self.monotonic()
            try:
                self.resolve(host, None)
            except (OSError, UnicodeError):
                return finish(DNS)
            add("wifi.dns.time", self._elapsed_ms(started), "ms")
            started = self.monotonic()
            try:
                self.fetch(self.target_url, HTTP_TIMEOUT)
            except (OSError, ValueError):
                return finish(HTTP)
            add("wifi.http.time", self._elapsed_ms(started), "ms")
        return finish(NONE)

    def _record_link(self, add):
        link = self._link()
        if link is None:
            self.association = None
            return False
        if "signal" in link:
            add("wifi.signal", link["signal"], "dBm")
        if "rate" in link:
            add("wifi.link.rate", link["rate"], "Mbit/s")
        self.association = {k: link[k] for k in ("bssid", "ssid", "band", "channel")}
        return True

    def _ping_gateway(self, add):
        gateway = self._gateway()
        if not gateway:
            return
        loss, latency = parse_ping(
            self._output(["ping", "-n", "-c", "10", "-i", "0.2", "-W", "1", "-I", self.interface, gateway])
        )
        add("wifi.gateway.loss", loss, "%")
        if latency is not None:
            add("wifi.gateway.latency", latency, "ms")

    def describe(self):
        """Bloc de l'instantané : la borne associée (BSSID), pour rattacher le capteur à la borne."""
        return {"wifi": dict(self.association) if self.association else {"bssid": None}}


def create(settings, run=subprocess.run):
    """Capteur construit depuis la section [wifi] de la configuration, ou None si elle est coupée."""
    if not settings or not settings.get("enabled"):
        return None
    return WifiProbe(
        interface=settings.get("interface", "wlan0"),
        target_url=settings.get("target_url"),
        gateway=settings.get("gateway"),
        every=settings.get("interval", 300),
        full_cycle_every=settings.get("full_cycle_every", 3),
        reconnect_command=settings.get("reconnect_command"),
        run=run,
    )
