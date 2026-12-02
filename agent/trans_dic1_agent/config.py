"""Configuration de l'agent : fichier INI, surchargé par les variables d'environnement.

Le jeton n'est jamais écrit dans le fichier de configuration lui-même : il est lu dans un fichier
dédié (droits 600) ou dans la variable TRANS_DIC1_AGENT_TOKEN, et n'apparaît dans aucun message.
"""

import configparser
import os
import re
import shlex
import stat
import sys

from . import winacl
from .actions import DEFAULT_TIMEOUT, ActionError, parse_actions


def _windows():
    return sys.platform == "win32"


def default_config_file():
    if _windows():
        return os.path.join(os.environ.get("ProgramData", r"C:\ProgramData"), "Trans-DIC1-Agent", "agent.conf")
    return "/etc/trans-dic1-agent/agent.conf"


def default_disk_path():
    """Système de fichiers mesuré par défaut : la racine sous Linux, le lecteur système sous Windows."""
    if _windows():
        return os.environ.get("SystemDrive", "C:") + "\\"
    return "/"


DEFAULT_CONFIG_FILE = default_config_file()

# Limites fixées par l'API (AgentMeasuresRequest) et par le contrôle de silence du backend (300 s).
MAX_BATCH = 500
SERVICE_NAME = re.compile(r"^[A-Za-z0-9_.@-]{1,64}$")
MIN_INTERVAL = 10
MAX_INTERVAL = 240


class ConfigError(Exception):
    """Configuration invalide : l'agent refuse de démarrer."""


class Config:
    def __init__(
        self,
        server_url,
        token,
        interval=60,
        disk_path=None,
        timeout=10.0,
        max_retries=3,
        backoff=2.0,
        buffer_limit=2000,
        ca_file=None,
        allow_insecure_http=False,
        proc_root="/proc",
        log_file=None,
        sys_root="/sys",
        services=(),
        auth_logs=None,
        access_logs=(),
        actions=None,
        action_timeout=DEFAULT_TIMEOUT,
        token_file=None,
        enroll_token_file=None,
        edr=True,
        wifi=None,
    ):
        self.server_url = server_url.rstrip("/")
        self.token = token
        # Où écrire le jeton reçu à l'inscription, et où lire le jeton d'inscription (ADR 0054).
        self.token_file = token_file
        self.enroll_token_file = enroll_token_file
        self.interval = interval
        self.edr = edr
        self.disk_path = disk_path or default_disk_path()
        self.timeout = timeout
        self.max_retries = max_retries
        self.backoff = backoff
        self.buffer_limit = buffer_limit
        self.ca_file = ca_file
        self.allow_insecure_http = allow_insecure_http
        self.proc_root = proc_root
        self.log_file = log_file
        self.sys_root = sys_root
        self.services = tuple(services)
        # Journaux d'authentification : ceux du système par défaut, sauf réglage explicite.
        self.auth_logs = tuple(auth_logs) if auth_logs is not None else None
        # Journaux d'accès web : rien par défaut, car leur chemin dépend du site servi.
        self.access_logs = tuple(access_logs)
        # Actions correctives autorisées sur cette machine (nom -> commande), vide par défaut.
        self.actions = dict(actions or {})
        self.action_timeout = action_timeout
        # Capteur Wi-Fi (ADR 0062) : None si la section [wifi] est absente ou coupée.
        self.wifi = dict(wifi) if wifi else None
        self.validate()

    @property
    def measures_url(self):
        return self.server_url + "/api/v1/agent/measures"

    @property
    def snapshot_url(self):
        return self.server_url + "/api/v1/agent/snapshot"

    @property
    def logs_url(self):
        return self.server_url + "/api/v1/agent/journaux"

    @property
    def actions_url(self):
        return self.server_url + "/api/v1/agent/actions"

    @property
    def enroll_url(self):
        return self.server_url + "/api/v1/agent/enroll"

    @property
    def needs_enrollment(self):
        """Pas encore de jeton personnel, mais un jeton d'inscription : l'agent s'inscrira."""
        return not self.token and bool(self.enroll_token_file)

    def validate(self):
        if not self.server_url.startswith(("https://", "http://")):
            raise ConfigError("server_url doit commencer par https://")
        if self.server_url.startswith("http://") and not self.allow_insecure_http:
            raise ConfigError(
                "server_url doit utiliser HTTPS : le jeton circulerait en clair "
                "(allow_insecure_http=true uniquement pour un test local)"
            )
        if self.needs_enrollment:
            if not self.token_file:
                raise ConfigError(
                    "token_file est obligatoire avec enroll_token_file : le jeton reçu y sera écrit"
                )
        elif not self.token or len(self.token) < 20 or any(c.isspace() for c in self.token):
            raise ConfigError("jeton d'agent absent ou invalide")
        if not MIN_INTERVAL <= self.interval <= MAX_INTERVAL:
            raise ConfigError(
                "interval doit être compris entre %d et %d secondes" % (MIN_INTERVAL, MAX_INTERVAL)
            )
        if self.timeout <= 0 or self.max_retries < 0 or self.backoff < 0:
            raise ConfigError("timeout, max_retries et backoff doivent être positifs")
        if self.buffer_limit < MAX_BATCH:
            raise ConfigError("buffer_limit doit être d'au moins %d mesures" % MAX_BATCH)
        for name in self.services:
            if not SERVICE_NAME.match(name):
                raise ConfigError("nom de service invalide : %s" % name)
        if self.ca_file and not os.path.isfile(self.ca_file):
            raise ConfigError("ca_file introuvable : %s" % self.ca_file)
        if not 1 <= self.action_timeout <= 600:
            raise ConfigError("action_timeout doit être compris entre 1 et 600 secondes")
        if self.wifi:
            _validate_wifi(self.wifi)

    def __repr__(self):
        # Jamais le jeton, même dans une trace de débogage.
        return "Config(server_url=%r, interval=%r, disk_path=%r)" % (
            self.server_url,
            self.interval,
            self.disk_path,
        )


WIFI_INTERFACE = re.compile(r"^[A-Za-z0-9_.-]{1,15}$")


def _validate_wifi(wifi):
    if not WIFI_INTERFACE.match(wifi.get("interface", "")):
        raise ConfigError("[wifi] interface invalide : %s" % wifi.get("interface"))
    if not 60 <= wifi.get("interval", 0) <= 3600:
        raise ConfigError("[wifi] interval doit être compris entre 60 et 3600 secondes")
    if not 0 <= wifi.get("full_cycle_every", -1) <= 100:
        raise ConfigError("[wifi] full_cycle_every doit être compris entre 0 et 100")
    target = wifi.get("target_url")
    if target and not target.startswith(("https://", "http://")):
        raise ConfigError("[wifi] target_url doit commencer par https:// ou http://")


def parse_wifi(section):
    """Section [wifi] du fichier (jamais l'environnement : une commande s'y trouve)."""
    if not section or not _flag(section.get("enabled", "false")):
        return None
    try:
        return {
            "enabled": True,
            "interface": section.get("interface", "wlan0").strip(),
            "target_url": section.get("target_url", "").strip() or None,
            "gateway": section.get("gateway", "").strip() or None,
            "interval": int(section.get("interval", 300)),
            "full_cycle_every": int(section.get("full_cycle_every", 3)),
            "reconnect_command": shlex.split(section.get("reconnect_command", "")) or None,
        }
    except ValueError as error:
        raise ConfigError("[wifi] valeur invalide : %s" % error)


def read_token_file(path):
    """Lit le jeton ; refuse un fichier ouvert à d'autres comptes que son propriétaire.

    Linux : droits 600. Windows : aucun accès accordé à Tout le monde, aux Utilisateurs ni aux
    Utilisateurs authentifiés (voir winacl).
    """
    if not os.path.isfile(path):
        raise ConfigError("fichier de jeton introuvable : %s" % path)
    if _windows():
        problem = winacl.token_file_problem(path)
        if problem:
            raise ConfigError(problem)
    elif os.stat(path).st_mode & (stat.S_IRWXG | stat.S_IRWXO):
        raise ConfigError("le fichier de jeton %s doit avoir les droits 600" % path)
    # utf-8-sig : un jeton collé dans le Bloc-notes et enregistré avec BOM reste valable.
    with open(path, encoding="utf-8-sig") as handle:
        return handle.read().strip()


def _has_content(path):
    """Vrai si le fichier existe et n'est pas vide (jeton déjà reçu)."""
    try:
        return os.path.getsize(path) > 0
    except OSError:
        return False


def _flag(value):
    return str(value).strip().lower() in ("1", "true", "yes", "oui")


def _paths(value):
    """Liste de chemins séparés par des virgules, sans les vides."""
    return [part.strip() for part in (value or "").split(",") if part.strip()]


def load(path=None, environ=None):
    """Construit la configuration depuis le fichier puis l'environnement (prioritaire)."""
    environ = os.environ if environ is None else environ
    path = path or environ.get("TRANS_DIC1_AGENT_CONFIG", DEFAULT_CONFIG_FILE)
    parser = configparser.ConfigParser()
    if os.path.isfile(path):
        # utf-8-sig : un fichier enregistré avec BOM (Bloc-notes, PowerShell 5.1) reste lisible.
        parser.read(path, encoding="utf-8-sig")
    section = parser["agent"] if parser.has_section("agent") else {}

    def get(name, default=None):
        return environ.get("TRANS_DIC1_AGENT_" + name.upper(), section.get(name, default))

    token = environ.get("TRANS_DIC1_AGENT_TOKEN")
    token_file = get("token_file")
    enroll_token_file = get("enroll_token_file") or None
    if not token:
        if token_file and _has_content(token_file):
            token = read_token_file(token_file)
        elif enroll_token_file:
            # Pas encore de jeton personnel : l'agent s'inscrira au démarrage (ADR 0054). Le jeton
            # d'inscription est vérifié dès maintenant (présence, droits), mais pas gardé en mémoire.
            read_token_file(enroll_token_file)
        elif token_file:
            token = read_token_file(token_file)
        else:
            raise ConfigError("ni token_file ni TRANS_DIC1_AGENT_TOKEN : jeton absent")

    server_url = get("server_url")
    if not server_url:
        raise ConfigError("server_url absent")
    # Les actions ne viennent que du fichier, jamais de l'environnement : une variable héritée ne
    # doit pas pouvoir ajouter une commande exécutable.
    try:
        actions = parse_actions(
            parser.items("actions", raw=True) if parser.has_section("actions") else (),
            dict(parser.items("action_descriptions", raw=True))
            if parser.has_section("action_descriptions")
            else {},
            windows=_windows(),
        )
    except ActionError as error:
        raise ConfigError(str(error))
    try:
        return Config(
            server_url=server_url,
            token=token,
            interval=int(get("interval", 60)),
            disk_path=get("disk_path") or None,
            timeout=float(get("timeout", 10)),
            max_retries=int(get("max_retries", 3)),
            backoff=float(get("backoff", 2)),
            buffer_limit=int(get("buffer_limit", 2000)),
            ca_file=get("ca_file") or None,
            allow_insecure_http=_flag(get("allow_insecure_http", "false")),
            proc_root=get("proc_root", "/proc"),
            log_file=get("log_file") or None,
            sys_root=get("sys_root", "/sys"),
            services=[s.strip() for s in get("services", "").split(",") if s.strip()],
            # « auth_logs=  » (vide) coupe la lecture ; absent, les journaux habituels du
            # système sont suivis. « access_logs » attend des chemins séparés par des virgules.
            auth_logs=_paths(get("auth_logs")) if get("auth_logs") is not None else None,
            access_logs=_paths(get("access_logs", "")),
            edr=_flag(get("edr", "true")),
            actions=actions,
            action_timeout=int(get("action_timeout", DEFAULT_TIMEOUT)),
            token_file=token_file,
            enroll_token_file=enroll_token_file,
            wifi=parse_wifi(parser["wifi"] if parser.has_section("wifi") else None),
        )
    except ValueError as error:
        raise ConfigError("valeur numérique invalide : %s" % error)
