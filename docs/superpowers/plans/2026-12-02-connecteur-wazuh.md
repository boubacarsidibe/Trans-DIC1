# Connecteur Wazuh — plan de développement

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal :** recevoir les alertes Wazuh dans Trans-DIC1, rattachées à la machine attaquée, et retirer l'EDR léger.

**Architecture :** Wazuh pousse chaque alerte JSON (niveau ≥ 7) par un script d'intégration vers `POST /api/v1/integrations/wazuh/alertes`, protégée par une clé partagée sur sa propre chaîne de sécurité. Un service du module `threat` rattache l'alerte à un équipement, la range dans un constat dédoublonné (`wazuh_finding`) et ouvre une alerte `SECURITY` par `SecurityAlerts`. L'écran « Sécurité des postes » est réécrit sur ces constats ; tout le code de l'EDR léger part.

**Tech Stack :** Java 21 / Spring Boot / JPA / Flyway / PostgreSQL ; React + Vitest ; Python 3 (bibliothèque standard) pour le script Wazuh et l'agent.

**Spec :** `docs/superpowers/specs/2026-12-02-connecteur-wazuh-design.md`

## Global Constraints

- Pas de Docker ni de virtualisation : tout se vérifie en natif (PostgreSQL local, `backend/mvnw`, `npm`, `python`).
- Ne jamais lancer la suite Maven complète pendant que des fichiers sont en cours d'édition (compilation concurrente) ; une classe de test à la fois : `backend/mvnw -q -Dtest=<Classe> test`.
- D'autres sessions écrivent dans ce dépôt : commiter **par chemins** (`git commit -- <fichiers>`), jamais `git add -A`. Aucune mention de Claude ni co-auteur dans les commits.
- Numéros de migration : **vérifier le dernier `V*` juste avant d'écrire** ; ce plan suppose V67 (index), V68 (Wazuh), V69 (retrait EDR léger). Ne jamais modifier une migration déjà appliquée (V65 reste).
- Textes visibles et messages en français, comme le reste de l'application.
- Clé : `integration.wazuh.key` (référence `env:WAZUH_INTEGRATION_KEY`), `integration.wazuh.previous-key` ; seuils `integration.wazuh.warning-level=7`, `integration.wazuh.critical-level=12` ; agrégation `integration.wazuh.distributed-threshold=20`, `integration.wazuh.distributed-window=10m` ; silence `integration.wazuh.silence-warning=24h`.
- Corps limité à 64 Kio ; `full_log` tronqué à 500 caractères ; seuls les champs listés par la spec sont lus.
- Sujet Wazuh des alertes : `SecurityAlerts.Subject.WAZUH("security:wazuh:")`.

## Review Focus

1. **Clé absente de la configuration** → la route répond 404 (pas 401, pas 500), et aucune clé vide ne doit être acceptée. Test dans la tâche 6.
2. **JSON partiel** (pas de `rule.mitre`, pas de `agent.ip`, pas de `data`) → alerte acceptée, champs manquants nuls, pas de 500. Test dans la tâche 2.
3. **Même alerte rejouée par le tampon du script** (même `id` Wazuh) → ignorée, compteur inchangé. Test dans la tâche 5.
4. **Agent rattaché après coup** → les alertes suivantes de cet agent vont à l'équipement choisi, même si son IP change. Test dans la tâche 7.
5. **Opérateur d'un site** → ne voit ni les constats ni les agents non rattachés des autres sites ; les non rattachés sont réservés aux administrateurs. Test dans la tâche 7.

---

### Task 1 : index partiel pour la recherche de l'alerte active

**Files :**
- Create : `backend/src/main/resources/db/migration/V67__alert_active_occurrence_prefix.sql`
- Test : `backend/src/test/java/sn/ept/transdic1/AlertActivePrefixIndexTests.java`

**Interfaces :** aucune ; profite à `AlertRepository.findFirstByOccurrenceKeyStartingWithAndStateIn`.

- [ ] **Step 1 : test qui échoue.** `@SpringBootTest @ActiveProfiles("test")`, via `JdbcTemplate` : `SET enable_seqscan = off`, puis `EXPLAIN SELECT * FROM alert WHERE occurrence_key LIKE 'security:wazuh:x%' AND state IN ('OPEN','IN_PROGRESS')` ; assertion : le plan contient `ix_alert_active_occurrence_prefix`.
- [ ] **Step 2 :** `backend/mvnw -q -Dtest=AlertActivePrefixIndexTests test` → FAIL (index absent).
- [ ] **Step 3 :** migration, exactement le SQL de la spec (`occurrence_key text_pattern_ops`, `WHERE state IN ('OPEN', 'IN_PROGRESS')`).
- [ ] **Step 4 :** même commande → PASS.
- [ ] **Step 5 :** commit `perf(alertes): index partiel pour retrouver l'alerte active par prefixe`.

### Task 2 : lecture d'une alerte Wazuh et sévérité

**Files :**
- Create : `backend/src/main/java/sn/ept/transdic1/threat/wazuh/WazuhAlert.java`, `WazuhAlertParser.java`, `WazuhSeverity.java`
- Test : `backend/src/test/java/sn/ept/transdic1/threat/wazuh/WazuhAlertParserTests.java`, fixtures `backend/src/test/resources/wazuh/*.json`

**Interfaces :**
- Produces : `record WazuhAlert(String id, Instant timestamp, String ruleId, int level, String description, List<String> groups, List<String> techniqueIds, List<String> techniqueNames, List<String> tactics, String agentId, String agentName, String agentIp, String location, String sourceIp, String user, String sampleLog)`.
- `WazuhAlertParser.parse(JsonNode) -> WazuhAlert` ; lève `IllegalArgumentException` si `rule.id` ou `rule.level` manquent.
- `WazuhSeverity.of(int level, int warningLevel, int criticalLevel) -> Optional<Severity>` (vide sous le seuil d'avertissement).

- [ ] **Step 1 : fixtures** (format Wazuh 4.x réel) : `5712-ssh-brute.json`, `60122-rdp-echec.json`, `550-integrite.json`, `510-rootcheck.json`, `agent000-routeur.json` (agent `000`, `location` = IP d'un routeur), `agent-inconnu.json`, `partiel.json` (sans `mitre`, `agent.ip`, `data`).
- [ ] **Step 2 : tests.** `parse(5712)` → `ruleId="5712"`, `level=10`, `techniqueIds` contient `"T1110"`, `sourceIp` non nul ; `parse(partiel)` → `techniqueIds` vide, `agentIp` nul, pas d'exception ; `sampleLog` d'un `full_log` de 2 000 caractères → longueur 500 ; `parse` sans `rule.level` → `IllegalArgumentException`. `WazuhSeverity.of(6,7,12)` vide, `of(7,…)` WARNING, `of(11,…)` WARNING, `of(12,…)` CRITICAL.
- [ ] **Step 3 :** `backend/mvnw -q -Dtest=WazuhAlertParserTests test` → FAIL.
- [ ] **Step 4 :** implémenter avec Jackson `JsonNode` (`path()` pour les champs absents).
- [ ] **Step 5 :** → PASS ; commit `feat(wazuh): lecture des alertes Wazuh et traduction du niveau`.

### Task 3 : stockage des constats Wazuh

**Files :**
- Create : `V68__wazuh.sql` ; `threat/wazuh/WazuhFinding.java`, `WazuhAgentLink.java`, `WazuhFindingRepository.java`, `WazuhAgentLinkRepository.java`, `WazuhSeenAlertRepository.java` (+ entité `WazuhSeenAlert.java`)
- Test : `backend/src/test/java/sn/ept/transdic1/WazuhPersistenceTests.java`

**Interfaces :**
- Produces : tables `wazuh_finding` (colonnes de la spec + `aggregated boolean`, `source_count int`, unique `subject_key`, index `last_seen_at`), `wazuh_agent_link` (clé `wazuh_agent_id`), `wazuh_seen_alert(id varchar primary key, received_at timestamptz)` — *choix du plan* : la déduplication par `id` Wazuh exigée par la spec (tampon) a besoin de garder les identifiants vus ; purgés après 7 jours.
- `WazuhFindingRepository.findBySubjectKey(String) -> Optional<WazuhFinding>` ; `countByEquipmentIdAndRuleIdAndAggregatedFalseAndFirstSeenAtAfter(UUID, String, Instant) -> long` ; `findByEquipmentIdIsNull() -> List<WazuhFinding>`.
- `WazuhFinding.seenAgain(Instant at, String alertId)` incrémente `occurrences`, met à jour `lastSeenAt`, `lastAlertId`. État : `EndpointFindingState` est **déplacé** vers `threat/wazuh/FindingState` (OPEN, LEGITIMATE, MALICIOUS) dans la tâche 10 ; ici, créer `FindingState` directement.

- [ ] **Step 1 : test** : sauvegarder un `WazuhFinding` puis le relire par `subject_key` ; deux constats de même `subject_key` → `DataIntegrityViolationException` ; `seenAgain` deux fois → `occurrences == 3`.
- [ ] **Step 2 :** FAIL. **Step 3 :** migration + entités + dépôts. **Step 4 :** PASS (et `PersistenceModelTests` seul, qui valide le schéma). **Step 5 :** commit `feat(wazuh): tables des constats et des agents Wazuh`.

### Task 4 : rattachement à un équipement

**Files :**
- Create : `threat/wazuh/WazuhEquipmentResolver.java`
- Modify : `inventory/repository/EquipmentRepository.java` (ajouter `Optional<Equipment> findFirstByNameIgnoreCase(String name)` s'il n'existe pas)
- Test : `backend/src/test/java/sn/ept/transdic1/WazuhEquipmentResolverTests.java`

**Interfaces :**
- Produces : `WazuhEquipmentResolver.resolve(WazuhAlert) -> Optional<Equipment>`. Ordre : lien mémorisé `wazuh_agent_link` par `agentId` ; `agentIp` = adresse de gestion ; `agentName` = nom (casse ignorée) ; pour l'agent `000` : `location` = adresse de gestion, sinon l'équipement dont l'adresse de gestion est l'IP du gestionnaire (`integration.wazuh.manager-address`, facultative ; sans elle, vide).
- Le module `threat` ne lit l'inventaire que par son dépôt, comme `EndpointSecurityService` aujourd'hui (respecter `ArchitectureTests`).

- [ ] **Step 1 : tests** pour chacune des quatre voies, plus : lien mémorisé prioritaire sur une IP qui pointe ailleurs ; agent inconnu → vide.
- [ ] **Step 2 :** FAIL. **Step 3 :** implémenter. **Step 4 :** PASS + `ArchitectureTests`. **Step 5 :** commit `feat(wazuh): rattachement des alertes a l'equipement vise`.

### Task 5 : ingestion, dédoublonnage, agrégation, alertes

**Files :**
- Create : `threat/wazuh/WazuhIngestionService.java`, `threat/wazuh/WazuhProperties.java` (`@ConfigurationProperties("integration.wazuh")`)
- Modify : `threat/service/SecurityAlerts.java` (ajouter `WAZUH("security:wazuh:")`), `threat/service/MitreAttack.java` (`WAZUH -> List.of()` : les techniques viennent de Wazuh)
- Test : `backend/src/test/java/sn/ept/transdic1/WazuhIngestionTests.java`

**Interfaces :**
- Consumes : tâches 2 à 4.
- Produces : `enum Outcome { OPENED, UPDATED, IGNORED_LEVEL, IGNORED_DUPLICATE, IGNORED_LEGITIMATE, UNLINKED }` ; `WazuhIngestionService.ingest(WazuhAlert, Instant now) -> Outcome`.
- Clé de sujet : `equipmentId + ":" + ruleId + (sourceIp != null ? ":" + sourceIp : "")` ; sujet agrégé : `equipmentId + ":" + ruleId + ":distribue"`. Non rattaché : `"agent:" + agentId + ":" + ruleId`.
- Message d'alerte : `description — agent <agentName> — source <sourceIp>` puis ` [MITRE ATT&CK T1110, …]` si Wazuh en fournit.

- [ ] **Step 1 : tests** (alertes construites depuis les fixtures) :
  - niveau 6 → `IGNORED_LEVEL`, rien en base ;
  - 5712 deux fois (ids différents) → `OPENED` puis `UPDATED`, une seule alerte `SECURITY` active, `occurrences == 2` ;
  - même `id` Wazuh rejoué → `IGNORED_DUPLICATE`, `occurrences` inchangé ;
  - constat jugé `LEGITIMATE` puis nouvelle occurrence → `IGNORED_LEGITIMATE`, aucune alerte ouverte ;
  - agent inconnu → `UNLINKED`, constat avec `equipmentId` nul, aucune alerte ;
  - 21 adresses différentes, même règle, même machine, en moins de 10 min → 20 constats individuels + 1 constat `aggregated` avec `source_count == 1` puis qui croît, et la 21ᵉ ne crée pas de 21ᵉ alerte ;
  - niveau 12 → alerte `CRITICAL` ; message contient `T1110`.
- [ ] **Step 2 :** FAIL. **Step 3 :** implémenter (une transaction par alerte ; enregistrer l'`id` dans `wazuh_seen_alert` en premier, conflit = doublon). **Step 4 :** PASS + `SecurityAsyncDispatchTests`. **Step 5 :** commit `feat(wazuh): constats dedoublonnes et alertes de securite`.

### Task 6 : la route d'intégration et sa chaîne de sécurité

**Files :**
- Create : `threat/wazuh/WazuhIntegrationSecurityConfig.java` (`@Order` avant la chaîne utilisateur, `securityMatcher("/api/v1/integrations/wazuh/**")`), `threat/wazuh/WazuhIntegrationController.java`, `threat/wazuh/WazuhMetrics.java`
- Test : `backend/src/test/java/sn/ept/transdic1/WazuhIntegrationApiTests.java`

**Interfaces :**
- Consumes : `WazuhIngestionService.ingest`.
- `POST /api/v1/integrations/wazuh/alertes` → 202 `{"outcome":"OPENED"}` ; 401 clé fausse ; 400 JSON illisible ou `rule` manquant ; 413 au-delà de 64 Kio ; 404 si aucune clé configurée.
- Clé comparée par `MessageDigest.isEqual` à `key` puis `previousKey`. Métriques Micrometer : `transdic1_wazuh_alerts_total{outcome}`, `transdic1_wazuh_rejected_total{reason}`.

- [ ] **Step 1 : tests** (`@TestPropertySource(properties="integration.wazuh.key=cle-de-test")`) : bonne clé → 202 ; ancienne clé (`previous-key`) → 202 ; mauvaise clé → 401 ; sans en-tête → 401 ; JSON cassé → 400 ; corps de 70 Kio → 413 ; un JWT utilisateur valide ne donne **pas** accès (401). Classe séparée sans clé configurée → 404 ; clé configurée à chaîne vide → 404.
- [ ] **Step 2 :** FAIL. **Step 3 :** implémenter. **Step 4 :** PASS + `AuthSecurityTests` + `OpenApiDocumentationTests`. **Step 5 :** commit `feat(wazuh): route d'integration protegee par cle partagee`.

### Task 7 : lecture, jugement et rattachement pour l'écran

**Files :**
- Create : `threat/wazuh/WazuhFindingController.java`, `threat/wazuh/WazuhQueryService.java`, `threat/wazuh/WazuhDtos.java`
- Test : `backend/src/test/java/sn/ept/transdic1/WazuhFindingApiTests.java`

**Interfaces :**
- `GET /api/v1/securite/wazuh/constats?etat=OPEN` → liste (`id, equipmentId, equipmentName, ruleId, level, description, techniques[], sourceIp, occurrences, aggregated, sourceCount, severity, state, firstSeenAt, lastSeenAt`) + `lastReceivedAt` (dernière alerte reçue).
- `POST /api/v1/securite/wazuh/constats/{id}/decision` corps `{"state":"LEGITIMATE"|"MALICIOUS"}` → audité par `SecurityAuditLog`.
- `GET /api/v1/securite/wazuh/agents-non-rattaches` (ADMIN seulement) → `agentId, agentName, agentIp, findings, lastSeenAt`.
- `POST /api/v1/securite/wazuh/agents/{agentId}/rattachement` corps `{"equipmentId":…}` (ADMIN) → crée le lien, rattache les constats existants de l'agent.
- Rôles et périmètre par site : mêmes règles que l'actuel `EndpointSecurityController` (le lire avant de le supprimer en tâche 10).

- [ ] **Step 1 : tests** : liste filtrée par état ; décision auditée ; opérateur limité à un site ne voit pas les constats d'un autre site ; opérateur → 403 sur les agents non rattachés ; rattachement puis nouvelle alerte du même agent avec une autre IP → rattachée à l'équipement choisi (Review Focus 4).
- [ ] **Step 2 :** FAIL. **Step 3 :** implémenter. **Step 4 :** PASS. **Step 5 :** commit `feat(wazuh): constats, jugement et rattachement des agents`.

### Task 8 : surveillance du lien et purge

**Files :**
- Create : `threat/wazuh/WazuhLinkWatch.java` (planifié toutes les heures), `threat/wazuh/WazuhRetentionService.java`
- Test : `backend/src/test/java/sn/ept/transdic1/WazuhLinkWatchTests.java`

**Interfaces :**
- `WazuhLinkWatch.check(Instant now)` : clé configurée et dernière alerte reçue plus vieille que `silence-warning` (ou jamais reçue depuis plus de 24 h après le démarrage) → ouvre un avertissement `SECURITY` sur l'équipement du gestionnaire si connu, sinon journalise et incrémente `transdic1_wazuh_silence_total`. Une seule alerte active (clé `security:wazuh:silence`).
- Purge quotidienne : constats `OPEN`/`LEGITIMATE` plus vieux que `threat.retention-days` (`MALICIOUS` gardés) ; `wazuh_seen_alert` plus vieux que 7 jours.

- [ ] **Step 1 : tests** : silence de 25 h → une alerte, deuxième appel → toujours une ; alerte reçue il y a 1 h → rien ; clé absente → rien ; purge garde le malveillant.
- [ ] **Step 2 :** FAIL. **Step 3 :** implémenter. **Step 4 :** PASS. **Step 5 :** commit `feat(wazuh): avertissement si Wazuh se tait, purge des constats`.

### Task 9 : écran « Sécurité des postes » sur Wazuh

**Files :**
- Create : `frontend/src/api/wazuh.js`
- Modify : `frontend/src/pages/EndpointSecurityPage.jsx` (réécrit), `frontend/src/pages/EndpointSecurityPage.test.jsx` (réécrit)
- Delete : `frontend/src/api/endpointSecurity.js`

**Interfaces :**
- `getWazuhFindings(state) `, `decideWazuhFinding(id, state)`, `getUnlinkedAgents()`, `linkAgent(agentId, equipmentId)`.
- Page : bandeau « Dernière alerte reçue de Wazuh : il y a … » (ou « Aucune alerte reçue » en avertissement) ; filtre par état ; tableau (machine, règle et description, niveau, occurrences, source ou « attaque distribuée (N adresses) », techniques avec lien `https://attack.mitre.org/techniques/T1110/` — sous-technique `T1110.001` → `/T1110/001/`) ; boutons Légitime / Malveillant ; encart « Agents Wazuh non rattachés » pour les administrateurs, avec choix d'équipement.

- [ ] **Step 1 : tests Vitest** (API simulée comme dans le test actuel) : le tableau affiche occurrences et techniques ; lien MITRE de `T1110.001` correct ; clic « Légitime » appelle `decideWazuhFinding(id, "LEGITIMATE")` ; encart non rattachés absent pour un opérateur, présent pour un administrateur ; sans alerte reçue, le bandeau d'avertissement s'affiche.
- [ ] **Step 2 :** `cd frontend && npx vitest run src/pages/EndpointSecurityPage.test.jsx` → FAIL. **Step 3 :** implémenter. **Step 4 :** PASS, puis `npx vitest run` complet et `npm run lint` s'il existe. **Step 5 :** commit `feat(ecran): securite des postes alimentee par Wazuh`.

### Task 10 : retrait de l'EDR léger côté serveur

**Files :**
- Create : `V69__retrait_edr_leger.sql` (`DROP TABLE endpoint_finding, endpoint_baseline, endpoint_profile`)
- Delete : `threat/controller/EndpointSecurityController.java`, `threat/service/EndpointSecurityService.java`, `threat/service/EndpointRules.java`, `threat/domain/EndpointFinding.java`, `EndpointFindingState.java`, `EndpointBaselineItem.java`, `threat/dto/EndpointDtos.java`, `threat/dto/EndpointReport.java`, `threat/repository/EndpointFindingRepository.java`, `EndpointBaselineRepository.java` (et le dépôt du profil s'il existe), tests `EndpointSecurityApiTests.java`, `threat/service/EndpointRulesTests.java`
- Modify : `SecurityAlerts.java` (retirer `ENDPOINT`), `MitreAttack.java`, configuration de sécurité qui cite `/api/v1/agent/securite-poste` ou `/securite/postes`, `PersistenceModelTests.java`

- [ ] **Step 1 :** `grep -rn "Endpoint\(Security\|Finding\|Baseline\|Rules\|Report\|Dtos\)\|securite-poste\|ENDPOINT" backend/src` → liste des références ; tout doit disparaître sauf V65.
- [ ] **Step 2 : test** ajouté à `WazuhIntegrationApiTests` : `POST /api/v1/agent/securite-poste` avec un jeton d'agent valide → 404 (les anciens agents s'arrêtent d'eux-mêmes sur 404).
- [ ] **Step 3 :** supprimer, migrer. **Step 4 :** le grep ne renvoie plus rien hors V65 ; une fois **aucune autre édition en cours**, suite Maven complète `backend/mvnw -q test` → verte. **Step 5 :** commit `refactor(securite): retrait de l'EDR leger, remplace par Wazuh`.

### Task 11 : retrait de l'EDR léger dans l'agent

**Files :**
- Delete : `agent/trans_dic1_agent/edr.py`, `agent/tests/test_edr.py`
- Modify : `agent.py` (retirer `security_supported`, `send_security_report_if_due` ou équivalent), `client.py` (retirer `send_security_report`), `config.py` (retirer `edr` ; une ligne `edr = …` dans un ancien `agent.conf` doit être **ignorée sans erreur**), `collectors/linux.py`, `collectors/windows.py` (retirer `security_report` et les appels Windows qui ne servaient qu'à lui), `agent/packaging/agent.conf.example`, `agent/packaging/windows/agent.conf.example`, `__init__.py` (`VERSION = "2.4.0"`)
- Test : `agent/tests/test_config.py`

- [ ] **Step 1 : test** `test_ancienne_option_edr_ignoree` : un fichier de configuration contenant `edr = false` se charge sans erreur.
- [ ] **Step 2 :** `cd agent && python -m unittest tests.test_config` → FAIL si l'option inconnue lève une erreur, sinon le test passe déjà (le garder). **Step 3 :** supprimer. **Step 4 :** `grep -rn "edr\|security_report\|securite-poste" agent/` vide ; `python -m unittest discover -s tests` vert. **Step 5 :** commit `refactor(agent): retrait de l'EDR leger, version 2.4.0`.

### Task 12 : script d'intégration Wazuh et test de charge

**Files :**
- Create : `integrations/wazuh/custom-transdic1` (lanceur shell, comme les intégrations livrées par Wazuh), `integrations/wazuh/custom-transdic1.py`, `integrations/wazuh/transdic1.conf.example` (`ca_file`), `integrations/wazuh/charge.py`, `integrations/wazuh/tests/test_custom_transdic1.py`

**Interfaces :**
- `custom-transdic1.py <fichier_alerte> <api_key> <hook_url>` (ordre des arguments d'`integratord`). Envoi HTTPS, délai 5 s, `Authorization: Bearer`. Échec (réseau, 5xx, 429) → ligne ajoutée à `/var/ossec/logs/transdic1-tampon.jsonl` (chemin surchargeable par variable `TRANSDIC1_TAMPON` pour les tests), borné à 10 000 lignes ; à chaque appel, le tampon est vidé d'abord, dans l'ordre. 4xx autre que 429 → journalisé, pas mis en tampon. Ne lève jamais d'exception vers `integratord` (code de sortie 0, sauf arguments invalides).
- `charge.py --url … --cle … --debit 50 --duree 600 --fixtures backend/src/test/resources/wazuh` : un tiers même sujet, un tiers sujets nouveaux, un tiers agents inconnus ; affiche p50/p95/p99, erreurs par code.

- [ ] **Step 1 : tests unittest** contre un petit serveur HTTP local (thread) : 202 → tampon vide ; serveur arrêté → l'alerte est dans le tampon ; serveur relancé, appel suivant → tampon vidé et deux POST reçus dans l'ordre ; 10 001 échecs → 10 000 lignes, la plus ancienne jetée ; 401 → pas de tampon ; `ca_file` inexistant → message clair, sortie 0, alerte en tampon.
- [ ] **Step 2 :** `python -m unittest discover -s integrations/wazuh/tests` → FAIL. **Step 3 :** implémenter. **Step 4 :** PASS.
- [ ] **Step 5 : charge.** Backend lancé en natif avec `WAZUH_INTEGRATION_KEY` ; `python integrations/wazuh/charge.py --debit 50 --duree 600 …`. Critères : p95 < 200 ms, zéro 5xx, une seule alerte active par sujet (requête SQL de contrôle consignée), occurrences = envois. Noter les chiffres pour `wazuh.md`. Si un critère échoue : s'arrêter et rapporter, ne pas ajuster les critères.
- [ ] **Step 6 :** commit `feat(wazuh): script d'integration avec tampon, test de charge`.

### Task 13 : documentation

**Files :**
- Create : `docs/adr/0061-connecteur-wazuh.md` (numéro à revérifier), `docs/devops/wazuh.md`
- Modify : `docs/adr/0058-edr-leger.md` (statut « remplacé par l'ADR 0061 »), `docs/adr/0031-passerelle-siem.md` (renvoi : le connecteur dédié est désormais retenu pour Wazuh), `docs/adr/README.md`, `docs/devops/agent.md`, `docs/devops/environment-variables.md`, `docs/user-guide/manuel-utilisateur.md`, `docs/api/openapi.yaml`, `docs/ARCHITECTURE-COMPLETE.md`, `CHANGELOG.md`
- Ne pas toucher : dossier technique, rapports, diaporamas de soutenance.

- [ ] **Step 1 :** `wazuh.md` couvre : prérequis CRI, installation du script (droits `root:wazuh`, `750`), bloc `ossec.conf` de la spec, `ca_file`, variable `WAZUH_INTEGRATION_KEY` et rotation à deux clés, essai (échec SSH volontaire → alerte visible), rattachement des agents, résultats du test de charge, recommandations au CRI (Sysmon, `firewall-drop` avec liste blanche, rôle Ansible Wazuh, détection de vulnérabilités).
- [ ] **Step 2 :** `grep -rln "EDR léger\|securite-poste" docs/devops docs/user-guide docs/api docs/ARCHITECTURE-COMPLETE.md` → plus aucune mention présentée comme actuelle.
- [ ] **Step 3 :** `OpenApiDocumentationTests` seul → PASS. **Step 4 :** commit `docs(wazuh): ADR 0061, guide d'installation, retrait de l'EDR leger`.
