"""Mesures étendues sous Windows, sans dépendance : kernel32, psapi, iphlpapi, pdh et advapi32.

Les compteurs disque passent par PDH avec leurs noms anglais (PdhAddEnglishCounterW), pour marcher
sur un Windows français. La requête PDH reste ouverte : un compteur de débit se calcule entre deux
lectures. Le réseau vient de GetIfTable2 (compteurs 64 bits, pas de débordement à 1 Gbit/s).
"""

import ctypes
import os
import platform
import shutil
import socket
import struct

from .. import discovery, edr
from ..metrics_windows import WindowsCollector
from .common import (
    MAX_INSTANCES,
    ActiveLinks,
    MAX_FOLLOWED,
    SERVICE_NAME,
    FullCollector,
    Rates,
    instance_key,
    top_processes,
    value,
)

# Décalages dans MIB_IF_ROW2 (taille 1352 octets) ; la table commence à 8 octets.
ROW_SIZE = 1352
ROW_ALIAS = 28
ROW_TYPE = 1128
ROW_FLAGS = 1152
ROW_OPER = 1156
ROW_IN_OCTETS = 1208
ROW_IN_ERRORS = 1240
ROW_OUT_OCTETS = 1280
ROW_OUT_ERRORS = 1312
IF_ETHERNET, IF_WIFI = 6, 71
FLAG_HARDWARE, FLAG_FILTER = 0x01, 0x02
OPER_UP = 1

DRIVE_FIXED = 3
PDH_FMT_DOUBLE = 0x00000200
SERVICE_RUNNING = 4
TH32CS_SNAPPROCESS = 2
PROCESS_QUERY_LIMITED = 0x1000
INVALID_HANDLE = ctypes.c_void_p(-1).value


def parse_if_table(raw):
    """Cartes physiques d'une table MIB_IF_TABLE2 : [(nom, connectée, in, out, erreurs)]."""
    count = struct.unpack_from("<I", raw, 0)[0]
    found = []
    for index in range(count):
        start = 8 + index * ROW_SIZE
        kind = struct.unpack_from("<I", raw, start + ROW_TYPE)[0]
        flags = raw[start + ROW_FLAGS]
        if kind not in (IF_ETHERNET, IF_WIFI) or not flags & FLAG_HARDWARE or flags & FLAG_FILTER:
            continue
        alias = raw[start + ROW_ALIAS : start + ROW_ALIAS + 514].decode("utf-16-le").split("\0", 1)[0]
        oper = struct.unpack_from("<I", raw, start + ROW_OPER)[0]
        received = struct.unpack_from("<Q", raw, start + ROW_IN_OCTETS)[0]
        sent = struct.unpack_from("<Q", raw, start + ROW_OUT_OCTETS)[0]
        errors = struct.unpack_from("<Q", raw, start + ROW_IN_ERRORS)[0]
        errors += struct.unpack_from("<Q", raw, start + ROW_OUT_ERRORS)[0]
        found.append((alias, oper == OPER_UP, received, sent, errors))
    return found[:MAX_INSTANCES]


class Win32Extended:  # pragma: no cover - appels système, exercés par les tests réels sous Windows
    """Appels système de la collecte étendue."""

    def __init__(self):
        from ctypes import wintypes

        self._wintypes = wintypes
        self.kernel32 = ctypes.WinDLL("kernel32", use_last_error=True)
        self.psapi = ctypes.WinDLL("psapi", use_last_error=True)
        self.iphlpapi = ctypes.WinDLL("iphlpapi", use_last_error=True)
        self.advapi32 = ctypes.WinDLL("advapi32", use_last_error=True)
        self.pdh = ctypes.WinDLL("pdh")
        self.kernel32.GetTickCount64.restype = ctypes.c_ulonglong
        self.kernel32.OpenProcess.restype = ctypes.c_void_p
        self.kernel32.OpenProcess.argtypes = [wintypes.DWORD, wintypes.BOOL, wintypes.DWORD]
        self.kernel32.CloseHandle.argtypes = [ctypes.c_void_p]
        self.kernel32.CreateToolhelp32Snapshot.restype = ctypes.c_void_p
        self.kernel32.CreateToolhelp32Snapshot.argtypes = [wintypes.DWORD, wintypes.DWORD]
        self.advapi32.OpenSCManagerW.restype = ctypes.c_void_p
        self.advapi32.OpenSCManagerW.argtypes = [wintypes.LPCWSTR, wintypes.LPCWSTR, wintypes.DWORD]
        self.advapi32.OpenServiceW.restype = ctypes.c_void_p
        self.advapi32.OpenServiceW.argtypes = [ctypes.c_void_p, wintypes.LPCWSTR, wintypes.DWORD]
        self.advapi32.CloseServiceHandle.argtypes = [ctypes.c_void_p]
        self.advapi32.QueryServiceStatus.argtypes = [ctypes.c_void_p, ctypes.c_void_p]
        self.query = ctypes.c_void_p()
        status = self.pdh.PdhOpenQueryW(None, None, ctypes.byref(self.query))
        if status != 0:
            raise OSError("PdhOpenQueryW a échoué (code %#x)" % (status & 0xFFFFFFFF))
        self.counters = {}

    def uptime(self):
        return self.kernel32.GetTickCount64() / 1000.0

    def performance(self):
        """(processus, threads, charge validée, limite de charge), en nombre et en octets."""

        class Info(ctypes.Structure):
            _fields_ = [
                ("cb", ctypes.c_ulong),
                ("commit_total", ctypes.c_size_t),
                ("commit_limit", ctypes.c_size_t),
                ("commit_peak", ctypes.c_size_t),
                ("physical_total", ctypes.c_size_t),
                ("physical_available", ctypes.c_size_t),
                ("system_cache", ctypes.c_size_t),
                ("kernel_total", ctypes.c_size_t),
                ("kernel_paged", ctypes.c_size_t),
                ("kernel_nonpaged", ctypes.c_size_t),
                ("page_size", ctypes.c_size_t),
                ("handles", ctypes.c_ulong),
                ("processes", ctypes.c_ulong),
                ("threads", ctypes.c_ulong),
            ]

        info = Info()
        info.cb = ctypes.sizeof(Info)
        if not self.psapi.GetPerformanceInfo(ctypes.byref(info), info.cb):
            raise OSError("GetPerformanceInfo a échoué")
        return {
            "processes": info.processes,
            "threads": info.threads,
            "commit_used": info.commit_total * info.page_size,
            "commit_limit": info.commit_limit * info.page_size,
            "physical_available": info.physical_available * info.page_size,
            "physical_total": info.physical_total * info.page_size,
        }

    def fixed_drives(self):
        mask = self.kernel32.GetLogicalDrives()
        found = []
        for index in range(26):
            if mask & (1 << index):
                letter = "%s:" % chr(65 + index)
                if self.kernel32.GetDriveTypeW(letter + "\\") == DRIVE_FIXED:
                    found.append(letter)
        return found[:MAX_INSTANCES]

    def rate_counter(self, path):
        """Valeur d'un compteur PDH ; None tant qu'il n'a pas deux lectures."""
        if path not in self.counters:
            handle = ctypes.c_void_p()
            status = self.pdh.PdhAddEnglishCounterW(self.query, ctypes.c_wchar_p(path), None, ctypes.byref(handle))
            if status != 0:
                raise OSError("compteur PDH refusé (code %#x)" % (status & 0xFFFFFFFF))
            self.counters[path] = handle
            return None

        class Value(ctypes.Structure):
            _fields_ = [("status", ctypes.c_ulong), ("double", ctypes.c_double)]

        result = Value()
        status = self.pdh.PdhGetFormattedCounterValue(
            self.counters[path], PDH_FMT_DOUBLE, None, ctypes.byref(result)
        )
        return result.double if status == 0 else None

    def collect_counters(self):
        self.pdh.PdhCollectQueryData(self.query)

    def if_table(self):
        pointer = ctypes.c_void_p()
        status = self.iphlpapi.GetIfTable2(ctypes.byref(pointer))
        if status != 0:
            raise OSError("GetIfTable2 a échoué (code %d)" % status)
        try:
            count = ctypes.cast(pointer, ctypes.POINTER(ctypes.c_ulong)).contents.value
            return ctypes.string_at(pointer, 8 + count * ROW_SIZE)
        finally:
            self.iphlpapi.FreeMibTable(pointer)

    def service_running(self, name):
        manager = self.advapi32.OpenSCManagerW(None, None, 0x0001)
        if not manager:
            raise OSError("gestionnaire de services inaccessible")
        try:
            handle = self.advapi32.OpenServiceW(manager, name, 0x0004)
            if not handle:
                return False
            try:
                status = (ctypes.c_ulong * 7)()
                if not self.advapi32.QueryServiceStatus(handle, status):
                    return False
                return status[1] == SERVICE_RUNNING
            finally:
                self.advapi32.CloseServiceHandle(handle)
        finally:
            self.advapi32.CloseServiceHandle(manager)

    def running_services(self, state=0x1):
        """Noms des services Win32 démarrés (EnumServicesStatusExW) ; state=0x3 : tous les
        services installés, démarrés ou non (télémétrie de sécurité, ADR 0058)."""
        return [name for name, _ in self._enumerate_services(state)]

    def all_services(self):
        """Tous les services Win32 : (nom, démarré, dwStartType, automatique différé).

        EnumServicesStatusExW (SERVICE_STATE_ALL) donne l'état ; QueryServiceConfigW le mode de
        démarrage et QueryServiceConfig2W (SERVICE_CONFIG_DELAYED_AUTO_START_INFO) le différé. Un
        service dont la configuration est illisible garde un mode inconnu (None)."""
        wintypes = self._wintypes
        query = self.advapi32.QueryServiceConfigW
        query.restype = wintypes.BOOL
        query.argtypes = [ctypes.c_void_p, ctypes.c_void_p, wintypes.DWORD, ctypes.POINTER(wintypes.DWORD)]
        query2 = self.advapi32.QueryServiceConfig2W
        query2.restype = wintypes.BOOL
        query2.argtypes = [
            ctypes.c_void_p, wintypes.DWORD, ctypes.c_void_p, wintypes.DWORD, ctypes.POINTER(wintypes.DWORD),
        ]
        services = self._enumerate_services(0x3)
        manager = self.advapi32.OpenSCManagerW(None, None, 0x0001)
        if not manager:
            raise OSError("gestionnaire de services inaccessible")
        found = []
        try:
            for name, state in services:
                start_type, delayed = None, False
                handle = self.advapi32.OpenServiceW(manager, name, 0x0001)  # SERVICE_QUERY_CONFIG
                if handle:
                    try:
                        needed = wintypes.DWORD(0)
                        query(handle, None, 0, ctypes.byref(needed))
                        if needed.value:
                            buffer = ctypes.create_string_buffer(needed.value)
                            if query(handle, buffer, needed.value, ctypes.byref(needed)):
                                # QUERY_SERVICE_CONFIGW : dwServiceType puis dwStartType.
                                start_type = ctypes.cast(buffer, ctypes.POINTER(wintypes.DWORD))[1]
                        flag = wintypes.BOOL(0)
                        if query2(handle, 3, ctypes.byref(flag), ctypes.sizeof(flag), ctypes.byref(needed)):
                            delayed = bool(flag.value)
                    finally:
                        self.advapi32.CloseServiceHandle(handle)
                found.append((name, state == SERVICE_RUNNING, start_type, delayed))
        finally:
            self.advapi32.CloseServiceHandle(manager)
        return found

    def _enumerate_services(self, state_filter):
        """(nom, état courant) des services Win32 ; state_filter 0x1 démarrés, 0x3 tous."""
        wintypes = self._wintypes

        class Status(ctypes.Structure):
            _fields_ = [
                (name, wintypes.DWORD)
                for name in (
                    "service_type", "current_state", "controls", "exit_code", "specific_exit_code",
                    "check_point", "wait_hint", "process_id", "flags",
                )
            ]

        class Entry(ctypes.Structure):
            _fields_ = [("name", wintypes.LPWSTR), ("display", wintypes.LPWSTR), ("status", Status)]

        enum = self.advapi32.EnumServicesStatusExW
        enum.restype = wintypes.BOOL
        enum.argtypes = [
            ctypes.c_void_p, ctypes.c_int, wintypes.DWORD, wintypes.DWORD, ctypes.c_void_p, wintypes.DWORD,
            ctypes.POINTER(wintypes.DWORD), ctypes.POINTER(wintypes.DWORD), ctypes.POINTER(wintypes.DWORD),
            wintypes.LPCWSTR,
        ]
        manager = self.advapi32.OpenSCManagerW(None, None, 0x0001 | 0x0004)
        if not manager:
            raise OSError("gestionnaire de services inaccessible")
        try:
            needed, returned, resume = wintypes.DWORD(0), wintypes.DWORD(0), wintypes.DWORD(0)
            enum(
                manager, 0, 0x30, state_filter, None, 0,
                ctypes.byref(needed), ctypes.byref(returned), ctypes.byref(resume), None,
            )
            size = needed.value + 4096
            buffer = ctypes.create_string_buffer(size)
            names = []
            for _ in range(32):
                done = enum(
                    manager, 0, 0x30, state_filter, buffer, size,
                    ctypes.byref(needed), ctypes.byref(returned), ctypes.byref(resume), None,
                )
                entries = ctypes.cast(buffer, ctypes.POINTER(Entry))
                names.extend((entries[i].name, entries[i].status.current_state) for i in range(returned.value))
                if done:
                    break
                if ctypes.get_last_error() != 234:  # ERROR_MORE_DATA
                    raise OSError("EnumServicesStatusExW a échoué (code %d)" % ctypes.get_last_error())
            return names
        finally:
            self.advapi32.CloseServiceHandle(manager)

    def tcp_listener_tables(self):
        """Tables TCP_TABLE_OWNER_PID_LISTENER d'IPv4 puis d'IPv6 (octets bruts, vides si refusées)."""
        wintypes = self._wintypes
        call = self.iphlpapi.GetExtendedTcpTable
        call.restype = wintypes.DWORD
        call.argtypes = [
            ctypes.c_void_p, ctypes.POINTER(wintypes.DWORD), wintypes.BOOL, wintypes.ULONG, ctypes.c_int, wintypes.ULONG,
        ]
        tables = []
        for family in (2, 23):  # AF_INET, AF_INET6
            size = wintypes.DWORD(0)
            call(None, ctypes.byref(size), False, family, 3, 0)
            buffer = ctypes.create_string_buffer(size.value + 4096)
            size = wintypes.DWORD(len(buffer))
            result = call(buffer, ctypes.byref(size), False, family, 3, 0)
            tables.append(buffer.raw[: size.value] if result == 0 else b"")
        return tables[0], tables[1]

    def tcp_all_tables(self):
        """Tables TCP_TABLE_OWNER_PID_ALL d'IPv4 puis d'IPv6 (connexions établies comprises)."""
        wintypes = self._wintypes
        call = self.iphlpapi.GetExtendedTcpTable
        call.restype = wintypes.DWORD
        call.argtypes = [
            ctypes.c_void_p, ctypes.POINTER(wintypes.DWORD), wintypes.BOOL, wintypes.ULONG, ctypes.c_int, wintypes.ULONG,
        ]
        tables = []
        for family in (2, 23):  # AF_INET, AF_INET6
            size = wintypes.DWORD(0)
            call(None, ctypes.byref(size), False, family, 5, 0)
            buffer = ctypes.create_string_buffer(size.value + 8192)
            size = wintypes.DWORD(len(buffer))
            result = call(buffer, ctypes.byref(size), False, family, 5, 0)
            tables.append(buffer.raw[: size.value] if result == 0 else b"")
        return tables[0], tables[1]

    def process_images(self):
        """[(nom, chemin de l'exécutable ou None)] : QueryFullProcessImageNameW, sans privilège."""
        wintypes = self._wintypes
        query = self.kernel32.QueryFullProcessImageNameW
        query.restype = wintypes.BOOL
        query.argtypes = [ctypes.c_void_p, wintypes.DWORD, wintypes.LPWSTR, ctypes.POINTER(wintypes.DWORD)]
        rows = []
        for pid, name, _, _ in self.processes():
            if pid in (0, 4):
                continue
            path = None
            handle = self.kernel32.OpenProcess(PROCESS_QUERY_LIMITED, False, pid)
            if handle:
                try:
                    buffer = ctypes.create_unicode_buffer(1024)
                    size = wintypes.DWORD(len(buffer))
                    if query(ctypes.c_void_p(handle), 0, buffer, ctypes.byref(size)):
                        path = buffer.value
                finally:
                    self.kernel32.CloseHandle(handle)
            rows.append((name, path))
        return rows

    def administrators(self):
        """Membres du groupe local Administrateurs, retrouvé par son SID (S-1-5-32-544) pour ne pas
        dépendre de la langue du système."""
        wintypes = self._wintypes
        netapi32 = ctypes.WinDLL("netapi32")
        sid = ctypes.c_void_p()
        convert = self.advapi32.ConvertStringSidToSidW
        convert.argtypes = [wintypes.LPCWSTR, ctypes.POINTER(ctypes.c_void_p)]
        if not convert("S-1-5-32-544", ctypes.byref(sid)):
            raise OSError("SID du groupe Administrateurs illisible")
        try:
            name = ctypes.create_unicode_buffer(256)
            domain = ctypes.create_unicode_buffer(256)
            name_size, domain_size, use = wintypes.DWORD(256), wintypes.DWORD(256), wintypes.DWORD(0)
            lookup = self.advapi32.LookupAccountSidW
            lookup.argtypes = [
                wintypes.LPCWSTR, ctypes.c_void_p, wintypes.LPWSTR, ctypes.POINTER(wintypes.DWORD),
                wintypes.LPWSTR, ctypes.POINTER(wintypes.DWORD), ctypes.POINTER(wintypes.DWORD),
            ]
            if not lookup(None, sid, name, ctypes.byref(name_size), domain, ctypes.byref(domain_size), ctypes.byref(use)):
                raise OSError("nom du groupe Administrateurs introuvable")
        finally:
            self.kernel32.LocalFree.argtypes = [ctypes.c_void_p]
            self.kernel32.LocalFree(sid)

        class Member(ctypes.Structure):
            _fields_ = [("domain_and_name", wintypes.LPWSTR)]

        members = netapi32.NetLocalGroupGetMembers
        members.restype = wintypes.DWORD
        members.argtypes = [
            wintypes.LPCWSTR, wintypes.LPCWSTR, wintypes.DWORD, ctypes.POINTER(ctypes.c_void_p), wintypes.DWORD,
            ctypes.POINTER(wintypes.DWORD), ctypes.POINTER(wintypes.DWORD), ctypes.POINTER(ctypes.c_size_t),
        ]
        buffer = ctypes.c_void_p()
        read, total, resume = wintypes.DWORD(0), wintypes.DWORD(0), ctypes.c_size_t(0)
        result = members(None, name.value, 3, ctypes.byref(buffer), 0xFFFFFFFF,
                         ctypes.byref(read), ctypes.byref(total), ctypes.byref(resume))
        if result != 0:
            raise OSError("NetLocalGroupGetMembers a échoué (code %d)" % result)
        try:
            entries = ctypes.cast(buffer, ctypes.POINTER(Member))
            return [entries[i].domain_and_name for i in range(read.value)]
        finally:
            netapi32.NetApiBufferFree.argtypes = [ctypes.c_void_p]
            netapi32.NetApiBufferFree(buffer)

    def installed_services(self):
        """Tous les services Win32 installés : un nouveau service se voit même arrêté."""
        return self.running_services(state=0x3)

    def processes(self):
        """[(pid, nom, temps CPU en s, mémoire en octets ou None)] ; illisibles : temps None."""

        class Entry(ctypes.Structure):
            _fields_ = [
                ("size", ctypes.c_ulong),
                ("usage", ctypes.c_ulong),
                ("pid", ctypes.c_ulong),
                ("heap", ctypes.c_size_t),
                ("module", ctypes.c_ulong),
                ("threads", ctypes.c_ulong),
                ("parent", ctypes.c_ulong),
                ("priority", ctypes.c_long),
                ("flags", ctypes.c_ulong),
                ("name", ctypes.c_wchar * 260),
            ]

        class Counters(ctypes.Structure):
            _fields_ = [
                ("cb", ctypes.c_ulong),
                ("faults", ctypes.c_ulong),
                ("peak_ws", ctypes.c_size_t),
                ("ws", ctypes.c_size_t),
                ("q1", ctypes.c_size_t),
                ("q2", ctypes.c_size_t),
                ("q3", ctypes.c_size_t),
                ("q4", ctypes.c_size_t),
                ("page", ctypes.c_size_t),
                ("peak_page", ctypes.c_size_t),
            ]

        snap = self.kernel32.CreateToolhelp32Snapshot(TH32CS_SNAPPROCESS, 0)
        if snap in (None, INVALID_HANDLE):
            raise OSError("CreateToolhelp32Snapshot a échoué")
        entry = Entry()
        entry.size = ctypes.sizeof(Entry)
        rows = []
        try:
            more = self.kernel32.Process32FirstW(snap, ctypes.byref(entry))
            while more:
                rows.append(self._process_row(entry.pid, entry.name, Counters))
                more = self.kernel32.Process32NextW(snap, ctypes.byref(entry))
        finally:
            self.kernel32.CloseHandle(snap)
        return rows

    def _process_row(self, pid, name, counters_type):
        handle = self.kernel32.OpenProcess(PROCESS_QUERY_LIMITED, False, pid)
        if not handle:
            return (pid, name, None, None)
        try:
            times = (ctypes.c_ulonglong * 4)()
            cpu = None
            if self.kernel32.GetProcessTimes(ctypes.c_void_p(handle), *[ctypes.byref(times, i * 8) for i in range(4)]):
                cpu = (times[2] + times[3]) / 10_000_000.0
            counters = counters_type()
            counters.cb = ctypes.sizeof(counters_type)
            memory = None
            if self.kernel32.K32GetProcessMemoryInfo(ctypes.c_void_p(handle), ctypes.byref(counters), counters.cb):
                memory = counters.ws
            return (pid, name, cpu, memory)
        finally:
            self.kernel32.CloseHandle(handle)


class WindowsFamilies:
    def __init__(self, api, services=(), rates=None, disk_usage=shutil.disk_usage):
        self.api = api
        self.configured = tuple(services)
        self.services = tuple(services)
        self.rates = rates or Rates()
        self.disk_usage = disk_usage
        self.processes = Rates()
        self.links = ActiveLinks()

    def system(self, at):
        info = self.api.performance()
        return [
            value("system.uptime", self.api.uptime(), "s", at),
            value("system.processes", info["processes"], "count", at),
            value("system.threads", info["threads"], "count", at),
        ]

    def memory(self, at):
        info = self.api.performance()
        measures = [value("memory.available", info["physical_available"], "B", at)]
        if info["commit_limit"]:
            measures.append(value("swap.usage", 100.0 * info["commit_used"] / info["commit_limit"], "%", at))
        return measures

    def disks(self, at):
        measures = []
        drives = self.api.fixed_drives()
        self.api.collect_counters()
        for letter in drives:
            usage = self.disk_usage(letter + "\\")
            if usage.total:
                measures.append(value(instance_key("disk.usage", letter), 100.0 * usage.used / usage.total, "%", at))
            measures.append(value(instance_key("disk.free", letter), usage.free, "B", at))
            for family, counter in (("disk.read", "Disk Read Bytes/sec"), ("disk.write", "Disk Write Bytes/sec")):
                rate = self.api.rate_counter("\\LogicalDisk(%s)\\%s" % (letter, counter))
                if rate is not None:
                    measures.append(value(instance_key(family, letter), rate, "B/s", at))
        return measures

    def network(self, at):
        measures = []
        for name, up, received, sent, errors in parse_if_table(self.api.if_table()):
            if not self.links.follow(name, up):
                continue
            measures.append(value(instance_key("net.up", name), 1 if up else 0, "state", at))
            for family, counter, factor, unit in (
                ("net.in", received, 8, "bit/s"),
                ("net.out", sent, 8, "bit/s"),
                ("net.errors", errors, 1, "/s"),
            ):
                rate = self.rates.rate(family + name, counter)
                if rate is not None:
                    measures.append(value(instance_key(family, name), rate * factor, unit, at))
        return measures

    def follow(self, names):
        """Services suivis depuis la plateforme (ADR 0056), en plus de ceux de la configuration."""
        extra = [n for n in names if SERVICE_NAME.match(n)][:MAX_FOLLOWED]
        self.services = tuple(dict.fromkeys(list(self.configured) + extra))

    def service_states(self, at):
        return [
            value(instance_key("service.up", name), 1 if self.api.service_running(name) else 0, "state", at)
            for name in self.services
            if SERVICE_NAME.match(name)
        ]

    def snapshot(self):
        info = self.api.performance()
        rows, partial = [], False
        seen = set()
        for pid, name, cpu_seconds, memory in self.api.processes():
            if pid == 0:
                continue
            if cpu_seconds is None or memory is None:
                partial = True
                continue
            seen.add(pid)
            rate = self.processes.rate(pid, cpu_seconds)
            rows.append((name, pid, 100.0 * (rate or 0.0) / (os.cpu_count() or 1), memory))
        self.processes.keep(seen)
        snapshot = {
            "hostname": socket.gethostname(),
            "os": "Windows",
            "osVersion": platform.version(),
            "architecture": platform.machine(),
            "cpuCount": os.cpu_count() or 0,
            "memoryTotal": info["physical_total"],
            "partial": partial,
            "processes": top_processes(rows),
        }
        snapshot.update(
            discovery.describe(
                lambda: discovery.windows_services(self.api),
                lambda: discovery.windows_listening_ports(self.api),
                lambda: discovery.windows_service_states(self.api),
            )
        )
        return snapshot


def create(config, clock):
    api = Win32Extended()
    families = WindowsFamilies(api, config.services)
    base = WindowsCollector(disk_path=config.disk_path, clock=clock)

    def cpu_detail(at):
        # cpu.user et cpu.system : mêmes temps que cpu.usage, découpés entre noyau et utilisateur.
        idle, kernel, user = base.api.split_times()
        rate_total = families.rates.rate("cpu.total", kernel + user)
        rate_user = families.rates.rate("cpu.user", user)
        rate_kernel = families.rates.rate("cpu.kernel", kernel - idle)
        if not rate_total:
            return []
        return [
            value("cpu.user", 100.0 * (rate_user or 0.0) / rate_total, "%", at),
            value("cpu.system", 100.0 * (rate_kernel or 0.0) / rate_total, "%", at),
        ]

    collector = FullCollector(
        base,
        [
            ("système", families.system),
            ("cpu", cpu_detail),
            ("mémoire", families.memory),
            ("disques", families.disks),
            ("réseau", families.network),
            ("services", families.service_states),
        ],
        clock,
    )
    collector.snapshot = families.snapshot
    collector.follow_services = families.follow
    collector.security_report = lambda: edr.report(edr.WindowsSecurity(api, edr.WindowsRegistry()), "Windows")
    return collector
