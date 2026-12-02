# Connecteur Wazuh : un vrai EDR à la place de l'EDR léger

- Date : 2026-12-02
- Statut : proposé
- Touche : ADR 0031 (passerelle SIEM), ADR 0058 (EDR léger, retiré par ce travail), ADR 0021 (récepteur syslog), ADR 0018 (périmètre par site)

## Pourquoi

Le CRI dit subir beaucoup d'attaques chaque jour, sans savoir précisément lesquelles ni sur quelles
machines. L'EDR léger de l'agent (ADR 0058) ne voit qu'un relevé toutes les 5 minutes, sans temps
réel ni réponse. Il faut un EDR gratuit et éprouvé, **Wazuh**, installé par le CRI, dont les alertes
arrivent dans Trans-DIC1 **rattachées à la machine attaquée**, pour profiter de l'astreinte, des
notifications et des incidents déjà en place.

La première valeur attendue est de **voir** : quelles machines sont visées, par quoi, à quel
rythme. Le blocage viendra ensuite, une fois le bruit compris.

## Objectifs

- Recevoir les alertes Wazuh en JSON, en temps quasi réel, sur une route dédiée de Trans-DIC1.
- Rattacher chaque alerte à l'équipement inventorié qui correspond à l'agent Wazuh.
- Traduire le niveau Wazuh en sévérité Trans-DIC1 et conserver la ou les techniques MITRE.
- Ouvrir une alerte `SECURITY` par sujet, mise à jour tant qu'elle reste ouverte, pour qu'une force
  brute de 10 000 tentatives ne fasse pas 10 000 alertes.
- Montrer ces constats à l'écran **Sécurité des postes**, désormais alimenté par Wazuh seul.
- **Retirer l'EDR léger** (agent, serveur, écran, tables) : décision du 2026-12-02, un vrai EDR le
  remplace.
- Livrer le script d'intégration côté Wazuh et la procédure d'installation pour le CRI.

## Non-objectifs

- Installer ou exploiter Wazuh : c'est le travail du CRI, sur un serveur Linux chez eux.
- Piloter la réponse active de Wazuh depuis Trans-DIC1 (blocage d'adresse, isolement) : elle se
  règle dans Wazuh.
- CrowdSec et Suricata : deuxième étape éventuelle, hors de ce travail.
- Rapatrier les journaux bruts de Wazuh : seules ses **alertes** arrivent.

## Anti-objectifs (ce qui serait un échec même si ça marche)

- Noyer l'astreinte : si chaque balayage venu d'Internet réveille quelqu'un, l'outil sera coupé.
- Des alertes attribuées au serveur Wazuh au lieu de la machine visée (le défaut de la voie syslog).
- Une route ouverte qui permettrait à n'importe qui d'injecter de fausses alertes.
- Casser les agents déjà installés en retirant l'EDR léger.

## Contraintes

- Pas de Docker ni de virtualisation sur le poste de développement : **Wazuh ne peut pas tourner
  ici**. Les tests s'appuient sur des alertes JSON réelles enregistrées (format Wazuh 4.x) ; l'essai
  de bout en bout se fait sur le serveur du CRI.
- Respect du périmètre par site (ADR 0018) et du découpage en modules (tests d'architecture).
- Rien de secret dans la base ni dans les écrans : la clé partagée est une référence de secret
  (`env:…`), comme les autres destinations.

## Approches envisagées

| | Approche | Ce qu'elle coûte | Ce qu'elle donne |
| --- | --- | --- | --- |
| A | Passerelle syslog existante (règle « Alerte d'un SIEM (Wazuh) » activée) | Presque rien | Toutes les alertes tombent sur l'équipement du serveur Wazuh : le récepteur rattache un événement à l'adresse qui l'émet (`NetworkEventIngestionService`). Pas de machine visée, pas de MITRE structuré. |
| **B** | **Connecteur dédié : Wazuh pousse ses alertes JSON vers une route de Trans-DIC1** | Une route, une table, un script Python côté Wazuh | Attribution à la bonne machine, sévérité et MITRE conservés, dédoublonnage par sujet |
| C | B + CrowdSec ou Suricata | Deux ou trois produits à exploiter pour le CRI | Blocage partagé, IDS réseau ; prématuré tant qu'on ne sait pas ce qui arrive |

**Choix : B**, validé le 2026-12-02. Il revient sur l'alternative écartée par l'ADR 0031 (« un
connecteur Wazuh dédié ») parce que le problème d'attribution rend la voie syslog inutilisable pour
un EDR. La passerelle syslog reste en place pour les autres SIEM.

## Conception

### Côté Wazuh : le script d'intégration

Wazuh appelle les intégrations personnalisées par `integratord` : un exécutable
`/var/ossec/integrations/custom-transdic1` reçoit le chemin d'un fichier contenant l'alerte JSON,
l'URL (`hook_url`) et la clé (`api_key`) déclarées dans `ossec.conf` :

```xml
<integration>
  <name>custom-transdic1</name>
  <hook_url>https://supervision.ept.sn/api/v1/integrations/wazuh/alertes</hook_url>
  <api_key>…clé partagée…</api_key>
  <level>7</level>
  <alert_format>json</alert_format>
</integration>
```

Le script, livré dans `integrations/wazuh/custom-transdic1.py` avec son lanceur shell, lit l'alerte,
la poste telle quelle en HTTPS avec l'en-tête `Authorization: Bearer <clé>`, délai court, et sort
sans bloquer `integratord` en cas d'échec (il journalise dans `integrations.log`). Python de la
bibliothèque standard uniquement : il tourne dans le Python embarqué de Wazuh.

### Côté Trans-DIC1 : la route

`POST /api/v1/integrations/wazuh/alertes`, sur sa propre chaîne de sécurité (comme
`AgentSecurityConfig`) :

- **Authentification par clé partagée** comparée en temps constant à la valeur de
  `integration.wazuh.key` (référence `env:WAZUH_INTEGRATION_KEY`). Route désactivée (404) si la
  clé n'est pas configurée. *Mon choix* : un jeton API classique hérite du rôle d'un utilisateur et
  ouvrirait toute l'API au serveur Wazuh.
- Corps : une alerte Wazuh JSON. Champs lus : `id`, `timestamp`, `rule.id`, `rule.level`,
  `rule.description`, `rule.groups`, `rule.mitre.id[]`, `rule.mitre.technique[]`,
  `rule.mitre.tactic[]`, `agent.id`, `agent.name`, `agent.ip`, `data.srcip`, `data.dstuser`,
  `full_log` (tronqué). Le reste est ignoré, pas stocké.
- Réponse `202` dès que l'alerte est acceptée (y compris ignorée volontairement), `401` sur clé
  fausse, `400` sur JSON illisible. Taille du corps limitée (64 Kio).

### Rattachement à un équipement

Dans l'ordre : `agent.ip` égale à l'adresse de gestion d'un équipement, puis `agent.name` égal à
son nom d'hôte (sans tenir compte de la casse). L'agent `000` (le gestionnaire Wazuh lui-même, qui
porte aussi les alertes reçues en syslog des routeurs et pare-feu) se rattache par le champ
`location` (l'adresse de l'appareil qui a émis le syslog) si elle correspond à un équipement, sinon à
l'équipement du gestionnaire.

**Agent inconnu** (machine non inventoriée) : l'alerte est conservée comme constat « non
rattaché », visible à l'écran avec le nom et l'IP de l'agent, **sans** ouvrir d'alerte. *Mon
choix* : la rejeter perdrait justement ce que le CRI veut découvrir ; l'ouvrir sur le gestionnaire
noierait la file. Un administrateur rattache l'agent à un équipement en un clic (correspondance
mémorisée `agent.id` → équipement), ce qui vaut pour les alertes suivantes.

### Sévérité

| Niveau Wazuh | Trans-DIC1 |
| --- | --- |
| < 7 | non envoyé (filtré par `<level>` côté Wazuh ; ignoré s'il arrive quand même) |
| 7 à 11 | avertissement |
| ≥ 12 | critique |

*Mon choix* : 7 est le seuil où Wazuh commence à signaler des événements « à regarder » (échecs
répétés, changements d'intégrité) ; 12 couvre les attaques réussies probables. Seuils réglables
(`integration.wazuh.warning-level`, `critical-level`).

### Sujet, dédoublonnage et alerte

- Un **sujet** = équipement + `rule.id` + (`data.srcip` si présent, sinon rien). Une force brute
  depuis une même adresse sur une même machine reste un seul constat, dont la date de dernière vue
  et un **compteur d'occurrences** sont mis à jour.
- Chaque nouveau sujet rattaché ouvre une alerte via `SecurityAlerts.open` avec un nouveau sujet
  `Subject.WAZUH("security:wazuh:")`, la clé étant `rule.id[:srcip]`. Le message reprend
  `rule.description`, l'agent et l'adresse source, et les techniques MITRE fournies par Wazuh (elles
  priment sur la table `MitreAttack`, qui ne connaît pas les règles Wazuh).
- Tant que l'alerte est ouverte, une nouvelle occurrence met son message à jour (comportement
  existant de `SecurityAlerts`) : pas d'empilement.
- Un sujet jugé **légitime** ne rouvre plus d'alerte (comme l'EDR léger).

### Stockage

Migration **V67** (prochain numéro libre au moment du développement ; d'autres sessions écrivent dans ce dépôt) :

- `wazuh_finding` : id, equipment_id (nullable = non rattaché), wazuh_agent_id, wazuh_agent_name,
  wazuh_agent_ip, rule_id, rule_level, description, techniques (texte, ex. `T1110,T1078`), tactics,
  source_ip, severity, subject_key (unique), occurrences, state (même énumération que
  `EndpointFindingState`), first_seen_at, last_seen_at, decided_by, decided_at, last_alert_id
  (Wazuh), sample_log (tronqué à 500 caractères).
- `wazuh_agent_link` : wazuh_agent_id (clé), equipment_id, linked_by, linked_at.
- `wazuh_finding` porte aussi `aggregated` (sujet « attaque distribuée ») et `source_count`.
- Index sur `wazuh_finding(last_seen_at)` pour l'écran et la purge.
- Purge : même durée de conservation que les événements de sécurité (`threat.retention-days`, 30 jours par défaut) pour les constats non jugés ; un constat jugé malveillant est gardé pour l'enquête.

La même migration supprime les tables de l'EDR léger (`endpoint_profile`, `endpoint_baseline`,
`endpoint_finding`) ; V65 n'est pas modifiée, Flyway l'ayant déjà appliquée.

### Écran

Sur **Sécurité des postes** :

- les constats Wazuh : niveau, nombre d'occurrences, adresse source, techniques avec lien
  MITRE, même jugement légitime / malveillant (audité) ;
- un encart **Agents Wazuh non rattachés** (administrateurs) avec le choix de l'équipement ;
- l'indication de la dernière alerte reçue de Wazuh, pour voir d'un coup d'œil si le lien est vivant.

API de lecture et de décision : `GET /api/v1/securite/wazuh/constats`,
`POST /api/v1/securite/wazuh/constats/{id}/decision`, `GET /api/v1/securite/wazuh/agents-non-rattaches`,
`POST /api/v1/securite/wazuh/agents/{agentId}/rattachement`. Rôles (opérateurs NOC, administrateurs) et
périmètre par site inchangés par rapport à l'écran actuel.

### Supervision du lien

Métriques Prometheus : alertes reçues, ignorées (niveau, légitime), non rattachées, rejetées (clé).
Si aucune alerte n'arrive pendant 24 h alors que le connecteur est configuré, un avertissement le
signale (Wazuh arrêté ou script cassé). *Mon choix* : 24 h, car un parc calme peut rester quelques
heures sans alerte de niveau 7.

### Documentation livrée

- ADR 0061 « Connecteur Wazuh », qui amende l'ADR 0031 sur le connecteur dédié.
- `docs/devops/wazuh.md` : installation du script, bloc `ossec.conf`, variable
  `WAZUH_INTEGRATION_KEY`, essai avec une alerte de test (`wazuh-logtest` ou un échec SSH volontaire),
  inventaire des machines, lecture de l'écran.

## Tenue en charge

### Volume attendu

Seules les alertes de niveau 7 et plus partent de Wazuh, une par une. Pour un parc d'école :
quelques dizaines à quelques milliers par jour, des pointes de quelques-unes par seconde pendant
une attaque. Wazuh corrèle déjà les répétitions (la règle 5712 ne part qu'après une série d'échecs
d'une même adresse). Chaque alerte coûte une requête HTTP et trois ou quatre requêtes en base.

### Correction : la recherche de l'alerte ouverte

`AlertRepository.findFirstByOccurrenceKeyStartingWithAndStateIn` (utilisée par `SecurityAlerts` et
neuf services de détection) fait un `LIKE 'préfixe%'`. L'index unique sur `occurrence_key` est un
B-tree ordinaire : avec une collation autre que `C`, PostgreSQL ne s'en sert pas pour un `LIKE`, et
lit toute la table `alert`, qui grossit avec l'historique. La migration ajoute :

```sql
CREATE INDEX ix_alert_active_occurrence_prefix
  ON alert (occurrence_key text_pattern_ops)
  WHERE state IN ('OPEN', 'IN_PROGRESS');
```

Index partiel : il ne contient que les alertes actives, donc reste petit. Le gain se vérifie par
`EXPLAIN` dans un test sur PostgreSQL (le plan doit citer l'index), pas seulement à l'œil.

### Test de charge

Un script (`integrations/wazuh/charge.py`, bibliothèque standard) rejoue des alertes Wazuh réelles
enregistrées contre un serveur lancé en natif : 50 alertes par seconde pendant 10 minutes, dont un
tiers sur un même sujet (force brute), un tiers sur des sujets nouveaux, un tiers d'agents inconnus.
Critères : p95 de la route sous 200 ms, aucune erreur 5xx, une seule alerte ouverte par sujet,
compteurs d'occurrences exacts. Les résultats sont consignés dans `docs/devops/wazuh.md`. Ce n'est
**pas** un test de toute la plateforme : il ne mesure que ce connecteur, sur le poste de développement.

## Retrait de l'EDR léger

Ce qui part :

- **Agent** : `edr.py`, l'option `edr` (`config.py`, `agent.conf.example` Linux et Windows),
  `send_security_report` (`client.py`), `security_report` des collecteurs Linux et Windows et les
  appels Windows qui ne servaient qu'à lui (chemin des processus, table TCP complète, membres des
  Administrateurs), `test_edr.py`. Version mineure suivante de l'agent.
- **Serveur** : `EndpointSecurityController`, `EndpointSecurityService`, `EndpointRules`, les
  entités, dépôts et DTO `Endpoint*`, la route `POST /api/v1/agent/securite-poste` et son entrée
  dans la configuration de sécurité, `GET /api/v1/securite/postes` et la décision associée, le
  sujet `SecurityAlerts.Subject.ENDPOINT` et ses repères dans `MitreAttack`, les tests
  `EndpointSecurityApiTests` et `EndpointRulesTests`.
- **Écran** : `EndpointSecurityPage` est réécrite sur les données Wazuh (même route, même entrée de
  menu « Sécurité des postes ») ; `api/endpointSecurity.js` est remplacé.

Ce qui reste valable :

- **Agents déjà installés** : ils continueront d'envoyer leur rapport ; le serveur répondra 404 et
  l'agent cesse alors de l'envoyer, sans erreur (comportement déjà prévu dans `client.py`). Aucune
  réinstallation forcée.
- **Historique des alertes** : les alertes déjà ouvertes avec la clé `security:poste:` restent dans
  l'historique et les incidents ; seuls les constats détaillés disparaissent avec leurs tables.

Documentation : l'ADR 0058 passe au statut « remplacé par l'ADR 0061 » ; mises à jour de
`docs/devops/agent.md`, `docs/user-guide/manuel-utilisateur.md`, `docs/api/openapi.yaml`,
`docs/ARCHITECTURE-COMPLETE.md`, du `CHANGELOG.md` et de l'index des ADR. *Mon choix* : les
documents déjà livrés (dossier technique, rapports, diaporama de soutenance) ne sont pas réécrits ;
ils décrivent l'état au moment de leur remise.

**Conséquence à dire au CRI** : une machine sans agent Wazuh n'a plus aucune surveillance de poste.
Les collectes de journaux et de trafic (ADR 0028, 0033) continuent, elles, pour toutes.

## Critiques, comparaison et réponses apportées

### Wazuh face aux autres outils gratuits

| Outil | Ce qu'il fait bien | Ce qui le limite ici |
| --- | --- | --- |
| **Wazuh** (retenu) | Agents Windows et Linux, règles et MITRE, intégrité des fichiers, vulnérabilités, réponse active, reçoit le syslog des routeurs | Plus HIDS/SIEM qu'EDR comportemental ; sous Windows, sa détection dépend beaucoup de **Sysmon** ; gestionnaire + indexeur gourmands (compter 8 Go de RAM tout-en-un) |
| Elastic Defend (offre gratuite) | Vrai EDR comportemental, blocage des rançongiciels | Exige Elasticsearch, Kibana et Fleet : plus lourd à exploiter que Wazuh pour le CRI |
| Velociraptor | Enquête et chasse après incident, excellent | Pas conçu pour alerter en continu |
| CrowdSec | Bloque le bruit venu d'Internet, listes partagées | Ce n'est pas un EDR : ne voit rien après l'intrusion |
| osquery / Fleet | Visibilité fine des postes | Rien ne détecte sans écrire ses propres requêtes |

Wazuh reste le meilleur compromis couverture / effort d'exploitation pour le CRI. Ce n'est pas un
EDR du marché : la qualité de détection dépend de sa configuration, d'où les recommandations
ci-dessous.

### Critiques de cette conception, et ce qui est fait

1. **Alertes perdues si Trans-DIC1 est indisponible** (le script poste et oublie). → Le script garde
   les alertes refusées ou non envoyées dans un fichier tampon local (`/var/ossec/logs/transdic1-tampon.jsonl`,
   borné à 10 000 lignes, les plus anciennes jetées) et le vide à l'appel suivant. Les doublons
   éventuels sont absorbés : `id` Wazuh déjà vu → ignoré.
2. **Attaque distribuée** (beaucoup d'adresses, même règle, même machine) : un sujet par adresse
   ferait autant d'alertes. → Au-delà de 20 sujets nouveaux de la même règle sur la même machine en
   10 minutes, les suivants sont rattachés à un sujet agrégé « attaque distribuée » (une seule
   alerte, nombre d'adresses dans le message). Seuils réglables.
3. **Certificat HTTPS de l'école** : une autorité interne ferait échouer le script. → Option
   `ca_file` dans le script (lue depuis un fichier de configuration à côté), jamais de désactivation
   de la vérification.
4. **Clé partagée en clair dans `ossec.conf`** : acceptable (fichier lisible par root et le groupe
   wazuh seulement). → Procédure de rotation dans `wazuh.md` : deux clés acceptées pendant le
   changement (`integration.wazuh.key` et `integration.wazuh.previous-key`).
5. **Retrait de l'EDR léger = trou de couverture** sur les machines sans agent Wazuh. → Pas de
   solution dans le code : c'est le déploiement. Voir la recommandation 3.
6. **Un processus Python par alerte côté Wazuh** : limite connue d'`integratord`. → Le seuil 7 la
   rend négligeable ; le test de charge le vérifie côté Trans-DIC1 seulement.

### Recommandations au CRI (hors code)

1. **Sysmon sur les postes et serveurs Windows**, avec une configuration communautaire reconnue
   (sysmon-modular ou SwiftOnSecurity), et les règles Sysmon de Wazuh : c'est ce qui rapproche
   Wazuh d'un vrai EDR sous Windows.
2. **Réponse active `firewall-drop`** pour la force brute venue d'Internet, avec une liste blanche
   des adresses d'administration, une durée de blocage limitée (ex. 1 h), et d'abord en observation.
3. **Déployer l'agent Wazuh partout**, avec le rôle Ansible officiel de Wazuh, ajouté au playbook de
   vagues existant (`deploy/ansible`) pour que chaque machine supervisée soit aussi protégée.
4. **Activer la détection de vulnérabilités** de Wazuh : elle dit quelles machines sont attaquables,
   pas seulement attaquées.
5. Plus tard, si le bruit Internet domine : **CrowdSec** sur les machines exposées (approche C).

## Prérequis côté CRI

- Un serveur Linux pour le gestionnaire Wazuh, et les agents Wazuh sur les serveurs et postes à
  protéger.
- Le gestionnaire Wazuh doit **joindre Trans-DIC1 en HTTPS** sur la route d'intégration (règle de
  pare-feu à ouvrir dans ce sens uniquement).
- Les machines protégées inventoriées dans Trans-DIC1, ou rattachées depuis l'encart des agents
  non rattachés.

## Laissé au développeur

- Le nom exact des classes et la place dans le module `threat`.
- Le format précis du message d'alerte, tant qu'il contient description, machine, source, MITRE.
- Le choix des alertes Wazuh d'exemple pour les tests (au moins : force brute SSH 5712, échec RDP
  Windows 60122, changement d'intégrité 550, rootcheck 510, alerte de l'agent 000 venue d'un
  routeur, agent inconnu).

## Limites assumées

- Rien ne sera essayé contre un vrai Wazuh sur le poste de développement ; le premier essai réel a
  lieu chez le CRI.
- Si `integratord` est en panne, les alertes de cette période sont perdues pour Trans-DIC1 (elles
  restent dans Wazuh). Pas de rattrapage par l'API Wazuh dans ce travail.
- Le rattachement par IP échoue pour les postes en DHCP dont l'adresse change : d'où le
  rattachement par nom puis la correspondance mémorisée par `agent.id`.
