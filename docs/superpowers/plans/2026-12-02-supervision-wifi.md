# Supervision du Wi-Fi — plan de développement

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal :** mesurer la qualité du Wi-Fi ressentie par les élèves, lire l'état des bornes auprès de leur contrôleur, et relancer les bornes restées bloquées après une coupure de courant.

**Architecture :** trois lots livrables séparément. Lot 1 : un collecteur `wifi` dans l'agent Python, posé sur un boîtier Linux (capteur), envoie des mesures `wifi.*` par le chemin d'ingestion existant ; le serveur rattache le capteur à la borne associée par BSSID et expose un état par zone (écran, page de statut). Lot 2 : un port `WifiControllerSource` et un adaptateur UniFi, sur le patron du connecteur d'hyperviseur (ADR 0055), publient des mesures `ap.*` par borne. Lot 3 : un détecteur de retour de courant par site, un bilan de reprise différé, et une action « redémarrer la borne par son contrôleur » sous les garde-fous de l'ADR 0057.

**Tech Stack :** Java 21 / Spring Boot / JPA / Flyway / PostgreSQL ; React + Vitest ; Python 3 (bibliothèque standard) pour l'agent.

**Spec :** `docs/superpowers/specs/2026-12-02-supervision-wifi-design.md` — ADR : `docs/adr/0062-supervision-wifi.md`

## Global Constraints

- Pas de Docker ni de virtualisation : tout se vérifie en natif (PostgreSQL local, `backend/mvnw`, `npm`, `python`). Aucun contrôleur ni borne réels : fixtures JSON enregistrées, faux serveur HTTP local, sorties de commandes enregistrées.
- Une classe de test à la fois, jamais la suite Maven complète pendant l'édition : `backend/mvnw -q -Dtest=<Classe> test`.
- D'autres sessions écrivent dans ce dépôt : commiter **par chemins** (`git commit -- <fichiers>`), jamais `git add -A`. Aucune mention de Claude ni co-auteur dans les commits.
- Numéros de migration : **vérifier le dernier `V*` juste avant d'écrire** (V68 au 2026-12-02 ; le plan Wazuh en réserve aussi). Ce plan les note `V<n>`, `V<n+1>`… dans l'ordre des tâches.
- Textes visibles en français.
- **Aucune donnée personnelle** : jamais d'adresse MAC, de nom ou d'adresse IP de client Wi-Fi en base, en journal ou à l'écran ; seuls des comptes agrégés.
- Secrets : références `env:NOM` seulement (jeton de lecture et jeton de redémarrage du contrôleur, distincts). Garde anti-SSRF et empreinte de certificat comme `ProxmoxHypervisorSource`.
- Seuils par défaut (spec) : capteur toutes les 300 s, cycle complet 1 fois sur 3 ; règles inactives « Wi-Fi inaccessible depuis la zone » (`wifi.ok` = 0, 3 fois de suite), « Signal faible » (`wifi.signal` < −75 dBm sur 15 min), « Connexion lente » (`wifi.dhcp.time` > 5000 ms), « Pertes élevées » (`wifi.gateway.loss` > 5 % sur 15 min) ; passage contrôleur toutes les 120 s ; retour de courant = 3 redémarrages en 10 min ou onduleur repassé sur secteur ; bilan 10 min après ; vérification de relance 5 min ; 2 relances automatiques par borne et par 24 h ; 5 relances simultanées au plus par site.
- Code d'étape en échec `wifi.fail.step` : 0 aucune, 1 `ASSOC`, 2 `DHCP`, 3 `DNS`, 4 `HTTP`.

## Review Focus

1. **Capteur sans réseau** : il ne peut pas envoyer pendant la panne. L'agent garde les relevés en file et les envoie au retour avec leur horodatage d'origine ; l'écran montre la panne au bon moment. Test dans la tâche 1.
2. **BSSID inconnu** (borne d'un autre réseau, borne non inventoriée) → mesure acceptée, rattachement vide, aucun 500. Test dans la tâche 3.
3. **Contrôleur injoignable** → une seule alerte sur le contrôleur, aucune borne déclarée en panne, et pas de bilan « borne muette » tiré de son silence. Tests dans les tâches 7 et 10.
4. **Coupure longue avec plusieurs vagues de redémarrage** → un seul fait « retour de courant » par fenêtre de 10 min, un seul bilan. Test dans la tâche 9.
5. **Relance demandée sur un commutateur, un routeur ou le contrôleur** (par l'API, à la main) → refus 409, rien n'est envoyé au contrôleur. Test dans la tâche 11.

---

## Lot 1 — Capteurs

### Task 1 : collecteur `wifi` de l'agent (Linux)

**Files :**
- Create : `agent/trans_dic1_agent/collectors/wifi.py`
- Create : `agent/tests/fixtures/wifi/iw_link_connected.txt`, `iw_link_disconnected.txt`, `ping_gateway.txt`, `ip_route.txt`
- Modify : `agent/trans_dic1_agent/config.py` (section `[wifi]`), `agent/trans_dic1_agent/agent.py` (brancher le collecteur si `[wifi] enabled = true`), `agent/agent.conf.example` (section commentée)
- Test : `agent/tests/test_wifi.py`

**Interfaces :**
- Produces : `WifiProbe(config, run=subprocess.run, clock=utc_now, resolve=socket.getaddrinfo, fetch=None)` ; `WifiProbe.collect() -> tuple[list[dict], dict]` : la liste de mesures au format `metrics.measure(key, value, collected_at)`, et un bloc descriptif `{"wifi": {"bssid": "aa:bb:cc:dd:ee:ff", "ssid": "...", "band": "5GHz", "channel": 36}}` (bssid `None` si non associé) ajouté à l'instantané envoyé au serveur.
- Config : `[wifi] enabled, interface (wlan0), target_url, gateway (vide = route par défaut), interval (300), full_cycle_every (3), reconnect_command (vide = `nmcli device reconnect <interface>`)`.

- [ ] **Step 1 : tests** — `test_connected_link_gives_signal_rate_and_bssid` (fixture connectée → `wifi.signal` = −58, `wifi.link.rate` = 433.3, bssid lu) ; `test_disconnected_gives_ok_zero_and_assoc_step` (`wifi.ok` = 0, `wifi.fail.step` = 1, pas de `wifi.signal`) ; `test_dns_failure_stops_before_http` (`resolve` lève → `wifi.fail.step` = 3, pas de `wifi.http.time`) ; `test_full_cycle_only_every_third_run` (3 appels → un seul `wifi.assoc.time` et `wifi.dhcp.time`) ; `test_gateway_loss_and_latency_from_ping` (fixture → loss 10.0, latency 4.2) ; `test_no_client_data_in_output` (aucune valeur ne ressemble à une MAC sauf `wifi.bssid`) ; `test_measures_queued_while_offline_keep_original_time` (client qui échoue → relevés gardés, envoyés au retour avec `collectedAt` d'origine ; réutiliser la file existante de `client.py` si elle existe, sinon l'ajouter ici).
- [ ] **Step 2 :** `python -m pytest agent/tests/test_wifi.py -q` → FAIL.
- [ ] **Step 3 :** implémenter. `iw dev <if> link` pour l'association ; cycle complet = `reconnect_command` puis attente de l'adresse (`ip -4 addr show <if>`) chronométrée, `wifi.assoc.time` jusqu'à « Connected », `wifi.dhcp.time` jusqu'à l'adresse, délai max 30 s ; DNS = hôte de `target_url` ; HTTP par `urllib.request` avec délai 10 s ; `ping -c 10 -i 0.2 -W 1 <passerelle>`. Toute commande par `run` (jamais de shell).
- [ ] **Step 4 :** tests → PASS, puis `python -m pytest agent/tests -q` → PASS.
- [ ] **Step 5 :** commit `feat(agent): collecteur wifi pour les capteurs de qualite`.

### Task 2 : capteur dans l'inventaire, zone, MAC de borne, règles prêtes

**Files :**
- Create : `backend/src/main/resources/db/migration/V<n>__capteurs_wifi.sql`
- Modify : `inventory/domain/EquipmentType.java` (+ `WIFI_SENSOR`), `inventory/domain/Equipment.java` (+ `zone` 120 car. nullable, + `macAddress` 17 car. nullable, normalisée minuscules `aa:bb:…`), DTO et contrôleur d'équipement, import CSV (`zone`, `mac`), `frontend/src/api/equipment.js`, `frontend/src/pages/EquipmentPage.jsx` (champs), `frontend/src/types/api.d.ts`, `docs/api/openapi.yaml`
- Test : `backend/src/test/java/sn/ept/transdic1/WifiInventoryTests.java`, `frontend/src/pages/EquipmentPage.test.jsx`

**Interfaces :**
- Produces : `Equipment.getZone()`, `Equipment.getMacAddress()` ; table `wifi_ap_bssid(equipment_id uuid, bssid varchar(17), seen_at timestamptz, primary key(bssid))` ; quatre règles inactives (noms et seuils de Global Constraints) limitées au type `WIFI_SENSOR` ; contrainte SQL : type `WIFI_SENSOR` accepté par la colonne `type`.

- [ ] **Step 1 : tests** — `createSensorWithZone` ; `macIsNormalisedAndUnique` (`AA-BB-CC-DD-EE-FF` → `aa:bb:cc:dd:ee:ff`, doublon → 409) ; `invalidMacRejected` (400) ; `wifiRulesExistInactive` (4 règles, `enabled = false`) ; `csvImportReadsZoneAndMac`.
- [ ] **Step 2 :** FAIL. **Step 3 :** migration et code. **Step 4 :** `WifiInventoryTests`, `PersistenceModelTests`, `EquipmentImportApiTests`, `OpenApiDocumentationTests` une à une → PASS ; `npx vitest run src/pages/EquipmentPage.test.jsx` → PASS.
- [ ] **Step 5 :** commit `feat(wifi): capteur, zone et adresse MAC dans l'inventaire`.

### Task 3 : rattacher le capteur à la borne associée

**Files :**
- Create : `backend/src/main/java/sn/ept/transdic1/inventory/service/WifiAssociationService.java`, `inventory/domain/WifiSensorAssociation.java`, son dépôt ; migration `V<n+1>__association_capteur_borne.sql` (`wifi_sensor_association(sensor_id uuid primary key, access_point_id uuid null, bssid varchar(17), ssid varchar(64), band varchar(8), channel int, observed_at timestamptz)`)
- Modify : `collection/service/AgentSnapshotService.java` (lire le bloc `wifi` et appeler le service)
- Test : `backend/src/test/java/sn/ept/transdic1/WifiAssociationTests.java`

**Interfaces :**
- Produces : `WifiAssociationService.record(UUID sensorId, String bssid, String ssid, String band, Integer channel, Instant at)` ; `Optional<UUID> resolveAccessPoint(String bssid)` : d'abord `wifi_ap_bssid`, sinon borne dont `macAddress` partage les 5 premiers octets du BSSID (unique, sinon vide).

- [ ] **Step 1 : tests** — `exactBssidFromControllerWins` ; `fallsBackOnFirstFiveOctetsOfApMac` ; `ambiguousPrefixGivesNoAccessPoint` ; `unknownBssidStoredWithoutAccessPoint` (Review Focus 2) ; `disconnectedSensorClearsAssociation` ; `snapshotWithoutWifiBlockChangesNothing` ; `otherSiteAccessPointNeverMatched` (borne d'un autre site que le capteur → vide).
- [ ] **Step 2–4 :** FAIL, implémenter, PASS (+ `ArchitectureTests`).
- [ ] **Step 5 :** commit `feat(wifi): rattachement du capteur a la borne associee`.

### Task 4 : état par zone, API et page de statut

**Files :**
- Create : `backend/src/main/java/sn/ept/transdic1/inventory/service/WifiZoneService.java`, `inventory/controller/WifiController.java`, `inventory/dto/WifiDtos.java`
- Modify : `statuspage/domain/ComponentSourceType.java` (+ `WIFI_ZONE`, source = site + nom de zone), `statuspage/service/ComponentStateEvaluator.java`, migration `V<n+2>__composant_zone_wifi.sql` (colonne `source_zone` sur le composant), `docs/api/openapi.yaml`
- Test : `backend/src/test/java/sn/ept/transdic1/WifiZoneTests.java`, `statuspage/StatusPageApiTests.java` (cas ajoutés)

**Interfaces :**
- Produces : `GET /api/v1/wifi/zones?siteId=` → `[{siteId, siteName, zone, state: OK|DEGRADED|DOWN|UNKNOWN, sensors, sensorsFailing, signalMedian, dhcpTimeMedian, lossMax, lastMeasureAt}]` ; `WifiZoneService.state(UUID siteId, String zone) -> ZoneState`.
- Règle d'état : aucun capteur mesuré depuis 15 min → `UNKNOWN` ; tous à `wifi.ok` = 0 → `DOWN` ; au moins un → `DEGRADED` ; sinon `OK`. Le composant public suit : `DOWN` → « en panne », `DEGRADED` → « perturbé », `UNKNOWN` → « inconnu ».

- [ ] **Step 1 : tests** — `zoneDownWhenAllSensorsFail`, `zoneDegradedWhenOneFails`, `zoneUnknownWhenSilent`, `operatorSeesOnlyOwnSiteZones` (ADR 0018), `publicComponentFollowsZoneNotApPing` (borne qui répond au ping, capteurs en échec → composant « en panne »).
- [ ] **Step 2–4 :** FAIL, implémenter, PASS (+ `OpenApiDocumentationTests`, `PublicStatusPageTests`).
- [ ] **Step 5 :** commit `feat(wifi): etat par zone et composant de page de statut`.

### Task 5 : écran « Wi-Fi », partie zones

**Files :**
- Create : `frontend/src/pages/WifiPage.jsx`, `frontend/src/api/wifi.js`, `frontend/src/pages/WifiPage.test.jsx`
- Modify : `frontend/src/App.jsx` (route `/wifi`), menu de navigation, `frontend/src/ui/labels.js`, `frontend/src/pages/StatusPageAdmin.jsx` (choix de source « Zone Wi-Fi »)

**Interfaces :** consomme `GET /api/v1/wifi/zones` (tâche 4).

- [ ] **Step 1 : tests** — affiche une ligne par zone avec son état en clair ; un clic ouvre l'historique des mesures `wifi.*` du capteur (lien vers l'écran de mesures existant) ; filtre par site ; message « Aucun capteur Wi-Fi » sans donnée.
- [ ] **Step 2–4 :** FAIL, implémenter dans le style de `HypervisorsPage.jsx`, `npx vitest run src/pages/WifiPage.test.jsx src/pages/StatusPagesPage.test.jsx` → PASS.
- [ ] **Step 5 :** commit `feat(wifi): ecran Wi-Fi par zone`.

## Lot 2 — Contrôleur

### Task 6 : port `WifiControllerSource` et adaptateur UniFi

**Files :**
- Create : `collection/port/WifiControllerSource.java`, `collection/port/WifiControllerEndpoint.java`, `collection/port/WifiControllerInventory.java`, `collection/port/WifiControllerException.java`, `collection/wifi/UnifiControllerSource.java`, `inventory/domain/WifiControllerKind.java` (`UNIFI`)
- Create : `backend/src/test/resources/wifi/unifi/login.json`, `stat_device.json` (2 bornes, une déconnectée `state: 0`), `stat_device_empty.json`
- Test : `backend/src/test/java/sn/ept/transdic1/collection/wifi/UnifiControllerSourceTests.java`

**Interfaces :**
- Produces :
  - `WifiControllerSource { WifiControllerKind kind(); WifiControllerInventory read(WifiControllerEndpoint e) throws WifiControllerException; void restart(WifiControllerEndpoint e, String deviceMac) throws WifiControllerException; }`
  - `WifiControllerEndpoint(String baseUrl, String site, String readTokenRef, String restartTokenRef, String certificateSha256, Duration timeout)`
  - `WifiControllerInventory(List<AccessPoint> accessPoints)` avec `AccessPoint(String mac, String ip, String name, boolean connected, int clients, Map<String,Double> channelUtilByBand, long uptimeSeconds, Double satisfaction, List<String> bssids)`.
- UniFi : clé d'API en en-tête `X-API-KEY` ; lecture `GET /proxy/network/api/s/{site}/stat/device` ; redémarrage `POST /proxy/network/api/s/{site}/cmd/devmgr` `{"cmd":"restart","mac":…}` avec le **jeton de redémarrage** uniquement. Réponse limitée à 2 Mio. Les champs clients (`sta_table`) ne sont **jamais** lus.

- [ ] **Step 1 : tests** (faux serveur `com.sun.net.httpserver` en TLS de test) — `readsTwoAccessPointsWithBssids` ; `disconnectedStateMapsToConnectedFalse` ; `readUsesReadTokenOnly` / `restartUsesRestartTokenOnly` ; `missingRestartTokenRefusesRestart` ; `wrongCertificateRefused` ; `privateAddressGuardApplies` (même garde que l'hyperviseur) ; `oversizedResponseRejected` ; `clientTableNeverParsed`.
- [ ] **Step 2–4 :** FAIL, implémenter, PASS.
- [ ] **Step 5 :** commit `feat(wifi): port de controleur et adaptateur UniFi`.

### Task 7 : configuration du contrôleur et passage de collecte

**Files :**
- Create : `collection/domain/WifiControllerConfig.java` (+ dépôt), `collection/service/WifiControllerCollectionService.java`, `collection/controller/WifiControllerConfigController.java`, migration `V<n+3>__controleur_wifi.sql` (`wifi_controller(id, site_id, kind, base_url, controller_site, read_token_ref, restart_token_ref, certificate_sha256, equipment_id null, vm_equipment_id null, interval_seconds default 120, enabled, auto_restart_after_power_return boolean default false)`)
- Modify : `docs/api/openapi.yaml`, `docs/devops/environment-variables.md`
- Test : `backend/src/test/java/sn/ept/transdic1/WifiControllerCollectionTests.java`

**Interfaces :**
- Consumes : `WifiControllerSource` (tâche 6), table `wifi_ap_bssid` (tâche 2).
- Produces : `WifiControllerCollectionService.pass(UUID controllerId)` ; mesures par borne `ap.connected` (100/0), `ap.clients`, `ap.channel.util.2g`, `ap.channel.util.5g`, `ap.uptime`, `ap.satisfaction` ; alerte `COLLECTION` « Borne déconnectée du contrôleur » ; alerte unique « Contrôleur Wi-Fi injoignable » sur `equipment_id` du contrôleur ; CRUD `/api/v1/wifi/controleurs` (administrateur ; référence `env:` obligatoire, jamais de valeur en clair).

- [ ] **Step 1 : tests** — `matchesAccessPointByMacThenIp` ; `unknownAccessPointProposedNotCreated` (apparaît dans les propositions d'import, aucun équipement créé) ; `bssidsWrittenToTable` ; `disconnectedApOpensCollectionAlertAndRecovers` ; `controllerDownOpensOneAlertAndLeavesApsAlone` (Review Focus 3) ; `plainSecretRefused` (400 sans `env:`) ; `siteScopeApplies`.
- [ ] **Step 2–4 :** FAIL, implémenter (tâche planifiée sous verrou comme `HypervisorCollectionService`), PASS (+ `ArchitectureTests`, `OpenApiDocumentationTests`).
- [ ] **Step 5 :** commit `feat(wifi): collecte des bornes aupres du controleur`.

### Task 8 : écran partie bornes et rapport mensuel Wi-Fi

**Files :**
- Modify : `inventory/controller/WifiController.java` (+ `GET /api/v1/wifi/bornes?siteId=`), `reporting/…` (section Wi-Fi du rapport mensuel), `frontend/src/pages/WifiPage.jsx` (+ onglet bornes), `frontend/src/pages/WifiPage.test.jsx`
- Test : `backend/src/test/java/sn/ept/transdic1/WifiReportTests.java`

**Interfaces :**
- Produces : `GET /api/v1/wifi/bornes` → `[{equipmentId, name, zone, connected, clients, channelUtil5g, channelUtil2g, uptimeSeconds, sensorsAssociated}]` ; section du rapport : par zone, part du temps `wifi.ok` = 0, signal médian, tableau heure × jour de la semaine des clients moyens et de l'occupation du canal, nombre de coupures et durée moyenne de reprise (tâche 10, vide avant).

- [ ] **Step 1 : tests** — `reportComputesDowntimeShareFromSensorMeasures` (données connues → 12,5 %) ; `saturationGridHasHourByWeekday` ; `reportWithoutSensorsSaysSo` ; tests Vitest de l'onglet.
- [ ] **Step 2–4 :** FAIL, implémenter, PASS.
- [ ] **Step 5 :** commit `feat(wifi): vue des bornes et rapport mensuel Wi-Fi`.

## Lot 3 — Reprise après coupure

### Task 9 : détecteur de retour de courant

**Files :**
- Create : `diagnostic/service/PowerReturnDetector.java` (ou `monitoring/` selon ArchUnit), `diagnostic/domain/PowerReturnEvent.java` (+ dépôt), migration `V<n+4>__retour_courant.sql` (`power_return_event(id, site_id, detected_at, trigger: UPS|REBOOT_BURST, equipment_count, review_due_at, reviewed_at null)`, + réglages par site `power_return_reboots default 3`, `power_return_window_minutes default 10`, `power_return_review_minutes default 10`)
- Test : `backend/src/test/java/sn/ept/transdic1/PowerReturnDetectorTests.java`

**Interfaces :**
- Consumes : traps `coldStart`/`warmStart` (`TrapDecoder`), mesure `system.uptime` qui retombe, mesure `ups.input.voltage` (modèle `apc-ups`).
- Produces : `PowerReturnDetector.onReboot(UUID equipmentId, Instant at)`, `onUpsInput(UUID equipmentId, double volts, Instant at)` ; événement `common.alerting.PowerReturned(UUID siteId, UUID eventId, Instant at)`.
- Onduleur : repassage sur secteur = tension ≥ 180 V après une valeur < 100 V.

- [ ] **Step 1 : tests** — `threeRebootsInTenMinutesMakeOneEvent` ; `twoRebootsMakeNothing` ; `wavesInSameWindowStayOneEvent` (Review Focus 4) ; `upsBackOnMainsMakesEvent` ; `rebootsOnDifferentSitesNeverCombine` ; `uptimeDropCountsAsReboot`.
- [ ] **Step 2–4 :** FAIL, implémenter, PASS.
- [ ] **Step 5 :** commit `feat(wifi): detection du retour de courant par site`.

### Task 10 : bilan de reprise et alerte « Wi-Fi non revenu »

**Files :**
- Create : `diagnostic/service/WifiRecoveryReviewService.java`, `diagnostic/domain/WifiRecoveryReview.java` (+ dépôt, lignes par borne), migration `V<n+5>__bilan_reprise_wifi.sql`
- Modify : `WifiPage.jsx` (+ onglet bilans), `WifiController.java` (`GET /api/v1/wifi/bilans`)
- Test : `backend/src/test/java/sn/ept/transdic1/WifiRecoveryReviewTests.java`

**Interfaces :**
- Consumes : `PowerReturned` (tâche 9), état `ap.connected` (tâche 7), sonde ICMP sinon.
- Produces : `WifiRecoveryReviewService.review(UUID eventId)` (tâche planifiée à `review_due_at`) → bilan `{returned: [...], silent: [...], verdict: ALL_BACK|SOME_SILENT|UNKNOWN}` ; alerte « Wi-Fi non revenu après coupure » sur le site si `SOME_SILENT`, avec la liste ; événement `WifiRecoveryNeeded(UUID reviewId, List<UUID> silentAccessPoints)`.

- [ ] **Step 1 : tests** — `allBackRecordsReviewWithoutAlertOrPage` ; `silentApsOpenOneSiteAlertWithNames` ; `controllerDownGivesUnknownNotSilent` (Review Focus 3) ; `withoutControllerUsesIcmp` ; `apInMaintenanceIgnored`.
- [ ] **Step 2–4 :** FAIL, implémenter, PASS.
- [ ] **Step 5 :** commit `feat(wifi): bilan de reprise apres coupure`.

### Task 11 : action « redémarrer la borne par son contrôleur »

**Files :**
- Create : `remediation/service/AccessPointRestartService.java`, migration `V<n+6>__relance_borne.sql` (exécutions : nouvelle sorte `AP_RESTART`, colonnes `controller_id`, `review_id null`)
- Modify : `remediation/service/RemediationService.java:93-97,245` (garde réseau inchangée pour les actions d'agent ; la nouvelle sorte a sa propre garde), `frontend/src/pages/WifiPage.jsx` (bouton « Relancer » sous approbation, sur une borne muette), `frontend/src/pages/RemediationPage*` si les exécutions y sont listées, `docs/api/openapi.yaml`
- Test : `backend/src/test/java/sn/ept/transdic1/AccessPointRestartTests.java`

**Interfaces :**
- Consumes : `WifiControllerSource.restart` (tâche 6), `WifiRecoveryNeeded` (tâche 10), mécanismes de vérification, limite et `RemediationNeedsHuman` de l'ADR 0057, action d'alimentation d'hyperviseur (ADR 0055).
- Produces : `AccessPointRestartService.request(UUID accessPointId, Reason reason, String requestedBy)` avec `Reason { POWER_RETURN_REVIEW, MANUAL }` ; `POST /api/v1/wifi/bornes/{id}/relance` (crée une demande sous approbation).
- Règles (spec) : seulement `WIFI_ACCESS_POINT` rattachée à un contrôleur ayant un `restart_token_ref` ; automatique seulement si `auto_restart_after_power_return` et `reason = POWER_RETURN_REVIEW` ; vérification `ap.connected` = 100 dans les 5 min ; 2 relances automatiques par borne / 24 h puis approbation d'office ; inefficace → approbation d'office et astreinte prévenue ; 5 en même temps par site au plus (les suivantes attendent) ; contrôleur injoignable et `vm_equipment_id` renseigné → demande d'alimentation de la VM sous approbation à la place, bornes en attente du retour du contrôleur ; audit `AP_RESTART_REQUESTED`, `AP_RESTART_DONE`, `AP_RESTART_FORCED_APPROVAL`.

- [ ] **Step 1 : tests** — `refusesSwitchRouterAndController` (409, faux contrôleur jamais appelé — Review Focus 5) ; `agentActionOnAccessPointStillRefused` (ADR 0057 intact) ; `manualRequestNeedsApproval` ; `autoOnlyInPowerReturnReviewWhenEnabled` ; `verifiedEffectiveWhenApReturns` / `ineffectiveForcesApprovalAndPagesOnCall` ; `rateLimitTwoPer24h` ; `atMostFiveConcurrentPerSite` ; `controllerDownProposesVmRestartFirst` ; `auditRowsWritten`.
- [ ] **Step 2–4 :** FAIL, implémenter, PASS (+ tests existants de remédiation un par un : `RemediationVerificationTests`, …).
- [ ] **Step 5 :** commit `feat(wifi): relance d'une borne par son controleur`.

### Task 12 : documentation et clôture

**Files :**
- Create : `docs/devops/capteur-wifi.md` (préparer un Raspberry Pi : agent, compte Wi-Fi dédié, section `[wifi]`, où le poser), `docs/devops/controleur-wifi.md` (créer les deux clés UniFi, droits minimaux, empreinte du certificat)
- Modify : `docs/adr/0062-supervision-wifi.md` (statut « acceptée, implémentée », seuils ajustés éventuels), `docs/adr/0057-correction-a-distance-enrichie.md` (renvoi vers l'amendement), `docs/adr/README.md`, `docs/user-guide/manuel-utilisateur.md` (écran Wi-Fi, bilans, relance), `backend/src/main/resources/templates/equipment/ubiquiti-unifi-ap.json` (description : renvoyer au connecteur), `CHANGELOG.md`

- [ ] **Step 1 :** écrire. **Step 2 :** `OpenApiDocumentationTests` seul → PASS ; `npx vitest run` → PASS ; `python -m pytest agent/tests -q` → PASS. **Step 3 :** commit `docs(wifi): guides capteur et controleur, ADR 0062 acceptee`.

## Bilan d'exécution (2026-12-02)

Les douze tâches sont faites (commits `8f7e47c` à la documentation). Les écarts au plan sont listés dans l'ADR 0062, section « Écarts de mise en œuvre » : lot 3 dans `collection` (règles d'architecture), rapport exposé par l'écran Wi-Fi et non par le PDF planifié, contrôleurs administrés par l'API seulement, retour de courant par passe planifiée idempotente, `PowerReturnDetectionService` au lieu de `PowerReturnDetector` (règle de nommage des services). `docs/api/openapi.yaml` reste à régénérer depuis le backend lancé (`curl http://localhost:8080/v3/api-docs.yaml -o docs/api/openapi.yaml`, puis `npm run api:types`), une fois commités les travaux en cours des autres sessions sur les mêmes contrats.
