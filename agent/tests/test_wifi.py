"""Capteur Wi-Fi (ADR 0062) : lecture de l'association, étapes chronométrées, étape en échec."""

import collections
import datetime
import os
import re
import tempfile
import unittest

from tests.support import TOKEN, fake_proc
from trans_dic1_agent import config
from trans_dic1_agent.agent import Agent
from trans_dic1_agent.client import SendError
from trans_dic1_agent.collectors import wifi

AT = datetime.datetime(2026, 12, 2, 10, 0, 0, tzinfo=datetime.timezone.utc)
FIXTURES = os.path.join(os.path.dirname(__file__), "fixtures", "wifi")
Result = collections.namedtuple("Result", "stdout returncode")


def fixture(name):
    with open(os.path.join(FIXTURES, name), encoding="utf-8") as handle:
        return handle.read()


def by_key(measures):
    return {m["key"]: m["value"] for m in measures}


class Clock:
    """Horloge monotone qui avance à chaque attente (et d'un pas à chaque lecture)."""

    def __init__(self, step=0.1):
        self.now = 1000.0
        self.step = step

    def monotonic(self):
        self.now += self.step
        return self.now

    def sleep(self, seconds):
        self.now += seconds


class FakeSystem:
    """Commandes simulées : iw, ip, ping et la commande de reconnexion."""

    def __init__(self, link="iw_link_connected.txt", address=True, ping="ping_gateway.txt"):
        self.link = link
        self.address = address
        self.ping = ping
        self.calls = []

    def run(self, args, **_):
        self.calls.append(list(args))
        if args[0] == "iw":
            return Result(fixture(self.link), 0)
        if args[:3] == ["ip", "-4", "-o"]:
            return Result(fixture("ip_addr.txt") if self.address else "", 0)
        if args[:2] == ["ip", "route"]:
            return Result(fixture("ip_route.txt"), 0)
        if args[0] == "ping":
            return Result(fixture(self.ping) if self.ping else "", 1)
        return Result("", 0)


def probe(system, clock=None, full_cycle_every=0, resolve=None, fetch=None, target="https://ent.ept.sn/"):
    clock = clock or Clock()
    return wifi.WifiProbe(
        interface="wlan0",
        target_url=target,
        full_cycle_every=full_cycle_every,
        run=system.run,
        resolve=resolve or (lambda host, port: [("ok",)]),
        fetch=fetch or (lambda url, timeout: None),
        monotonic=clock.monotonic,
        sleep=clock.sleep,
    )


class ParseTests(unittest.TestCase):
    def test_lecture_de_l_association(self):
        link = wifi.parse_link(fixture("iw_link_connected.txt"))
        self.assertEqual(link["bssid"], "aa:bb:cc:00:11:22")
        self.assertEqual(link["ssid"], "EPT-Etudiants")
        self.assertEqual((link["band"], link["channel"]), ("5GHz", 36))
        self.assertEqual(link["signal"], -58.0)
        self.assertEqual(link["rate"], 433.3)

    def test_non_associe(self):
        self.assertIsNone(wifi.parse_link(fixture("iw_link_disconnected.txt")))

    def test_bandes_et_canaux(self):
        self.assertEqual(wifi.band_and_channel(2437), ("2.4GHz", 6))
        self.assertEqual(wifi.band_and_channel(5500), ("5GHz", 100))
        self.assertEqual(wifi.band_and_channel(5975), ("6GHz", 5))
        self.assertEqual(wifi.band_and_channel(900), (None, None))

    def test_ping_illisible_compte_pour_100_pourcent_de_pertes(self):
        self.assertEqual(wifi.parse_ping(""), (100.0, None))


class ProbeTests(unittest.TestCase):
    def test_associe_donne_signal_debit_et_bssid(self):
        sensor = probe(FakeSystem())
        values = by_key(sensor.read(AT))
        self.assertEqual(values["wifi.signal"], -58.0)
        self.assertEqual(values["wifi.link.rate"], 433.3)
        self.assertEqual(values["wifi.ok"], 100)
        self.assertEqual(values["wifi.fail.step"], wifi.NONE)
        self.assertIn("wifi.dns.time", values)
        self.assertIn("wifi.http.time", values)
        self.assertEqual(sensor.describe()["wifi"]["bssid"], "aa:bb:cc:00:11:22")

    def test_unites(self):
        units = {m["key"]: m["unit"] for m in probe(FakeSystem()).read(AT)}
        self.assertEqual(units["wifi.signal"], "dBm")
        self.assertEqual(units["wifi.link.rate"], "Mbit/s")
        self.assertEqual(units["wifi.dns.time"], "ms")
        self.assertEqual(units["wifi.gateway.loss"], "%")

    def test_non_associe_donne_echec_a_l_association(self):
        sensor = probe(FakeSystem(link="iw_link_disconnected.txt"))
        values = by_key(sensor.read(AT))
        self.assertEqual(values["wifi.ok"], 0)
        self.assertEqual(values["wifi.fail.step"], wifi.ASSOC)
        self.assertNotIn("wifi.signal", values)
        self.assertEqual(sensor.describe(), {"wifi": {"bssid": None}})

    def test_sans_adresse_echec_au_dhcp(self):
        values = by_key(probe(FakeSystem(address=False)).read(AT))
        self.assertEqual(values["wifi.fail.step"], wifi.DHCP)
        self.assertIn("wifi.signal", values)

    def test_echec_dns_arrete_avant_http(self):
        fetched = []

        def resolve(host, port):
            raise OSError("pas de serveur DNS")

        values = by_key(probe(FakeSystem(), resolve=resolve, fetch=lambda u, t: fetched.append(u)).read(AT))
        self.assertEqual(values["wifi.fail.step"], wifi.DNS)
        self.assertNotIn("wifi.http.time", values)
        self.assertEqual(fetched, [])

    def test_echec_http(self):
        def fetch(url, timeout):
            raise OSError("délai dépassé")

        values = by_key(probe(FakeSystem(), fetch=fetch).read(AT))
        self.assertEqual(values["wifi.fail.step"], wifi.HTTP)
        self.assertIn("wifi.dns.time", values)

    def test_sans_cible_seules_les_etapes_reseau(self):
        values = by_key(probe(FakeSystem(), target=None).read(AT))
        self.assertEqual(values["wifi.ok"], 100)
        self.assertNotIn("wifi.dns.time", values)

    def test_pertes_et_latence_vers_la_passerelle(self):
        system = FakeSystem()
        values = by_key(probe(system).read(AT))
        self.assertEqual(values["wifi.gateway.loss"], 10.0)
        self.assertEqual(values["wifi.gateway.latency"], 4.21)
        ping = [c for c in system.calls if c[0] == "ping"][0]
        self.assertEqual(ping[-1], "10.20.0.1")

    def test_cycle_complet_un_releve_sur_trois(self):
        clock = Clock()
        system = FakeSystem()
        sensor = probe(system, clock=clock, full_cycle_every=3)
        cycles = 0
        for _ in range(3):
            values = by_key(sensor.read(AT))
            cycles += "wifi.assoc.time" in values and "wifi.dhcp.time" in values
            clock.sleep(300)
        self.assertEqual(cycles, 1)
        self.assertEqual(sum(1 for c in system.calls if c[0] == "nmcli"), 1)

    def test_cycle_complet_sans_association_echoue_a_l_association(self):
        clock = Clock()
        values = by_key(probe(FakeSystem(link="iw_link_disconnected.txt"), clock=clock, full_cycle_every=1).read(AT))
        self.assertEqual(values["wifi.fail.step"], wifi.ASSOC)
        self.assertNotIn("wifi.assoc.time", values)

    def test_releve_a_son_propre_rythme(self):
        clock = Clock()
        sensor = probe(FakeSystem(), clock=clock)
        self.assertTrue(sensor.read(AT))
        clock.sleep(60)
        self.assertEqual(sensor.read(AT), [])
        clock.sleep(300)
        self.assertTrue(sensor.read(AT))

    def test_aucune_donnee_d_un_autre_client(self):
        mac = re.compile(r"([0-9a-f]{2}:){5}[0-9a-f]{2}", re.I)
        sensor = probe(FakeSystem())
        for measure in sensor.read(AT):
            self.assertNotRegex(str(measure["value"]), mac)
            self.assertTrue(measure["key"].startswith("wifi."))
        self.assertEqual(set(sensor.describe()["wifi"]), {"bssid", "ssid", "band", "channel"})


class QueueTests(unittest.TestCase):
    """Pendant la panne du Wi-Fi, le capteur ne peut rien envoyer : les relevés attendent."""

    def test_releves_gardes_hors_ligne_avec_leur_heure(self):
        sensor = probe(FakeSystem(link="iw_link_disconnected.txt"))

        class Collector:
            def collect(self):
                return sensor.read(AT)

        class Client:
            def __init__(self):
                self.up = False
                self.sent = []

            def send(self, batch):
                if not self.up:
                    raise SendError("réseau injoignable")
                self.sent.extend(batch)
                return {}

        settings = config.Config(server_url="https://exemple.test", token=TOKEN)
        client = Client()
        agent = Agent(settings, Collector(), client)
        agent.enqueue(Collector().collect())
        agent.flush()
        self.assertTrue(agent.pending)
        client.up = True
        agent.flush()
        self.assertTrue(client.sent)
        self.assertTrue(all(m["collectedAt"] == "2026-12-02T10:00:00.000Z" for m in client.sent))


class ConfigTests(unittest.TestCase):
    def write(self, text):
        handle = tempfile.NamedTemporaryFile("w", suffix=".conf", delete=False, encoding="utf-8")
        handle.write("[agent]\nserver_url = https://exemple.test\n" + text)
        handle.close()
        self.addCleanup(os.unlink, handle.name)
        return handle.name

    def load(self, text):
        return config.load(self.write(text), environ={"TRANS_DIC1_AGENT_TOKEN": TOKEN})

    def test_section_absente_capteur_coupe(self):
        self.assertIsNone(self.load("").wifi)

    def test_section_lue(self):
        settings = self.load(
            "[wifi]\nenabled = true\ninterface = wlan1\ntarget_url = https://ent.ept.sn/\n"
            "interval = 120\nfull_cycle_every = 0\nreconnect_command = nmcli device reconnect wlan1\n"
        )
        self.assertEqual(settings.wifi["interface"], "wlan1")
        self.assertEqual(settings.wifi["interval"], 120)
        self.assertEqual(settings.wifi["reconnect_command"], ["nmcli", "device", "reconnect", "wlan1"])

    def test_valeurs_refusees(self):
        for bad in ("interval = 10", "interface = wl an0", "target_url = ftp://x", "full_cycle_every = -1"):
            with self.subTest(bad=bad), self.assertRaises(config.ConfigError):
                self.load("[wifi]\nenabled = true\n" + bad + "\n")

    def test_le_collecteur_linux_ajoute_la_famille_et_le_bloc(self):
        from trans_dic1_agent.collectors import linux

        settings = self.load("[wifi]\nenabled = true\n")
        settings.proc_root = fake_proc()
        collector = linux.create(settings, lambda: AT)
        self.assertIn("wifi", [name for name, _ in collector.families])


if __name__ == "__main__":
    unittest.main()
