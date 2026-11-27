# La collecte : mesures et événements

## Le principe : plusieurs sources, un seul point d'entrée

Les mesures arrivent par six chemins, mais elles finissent toutes au même endroit, `MeasureIngestionService`. Ce choix a une conséquence importante : la validation, le stockage et l'évaluation des alertes sont **écrits une seule fois**, et une nouvelle source ne demande que d'écrire sa lecture.

| Source | Sens | Fréquence | Ce qu'elle apporte |
| --- | --- | --- | --- |
| Agent | la machine envoie | 60 s par défaut (10 s au minimum) | système d'un serveur : processeur, mémoire, disques, réseau, services |
| SNMP | le serveur va lire | intervalle par équipement | équipements réseau : indicateurs constructeur, interfaces |
| Sondes | le serveur teste | intervalle par sonde | services distants : joignabilité, temps de réponse, certificat |
| Hyperviseur | le serveur va lire | intervalle par connecteur | hôtes et VM : état, charge, sans rien installer |
| Proxy de site | le relais envoie | par lots | mesures d'un bâtiment, rejouées après une coupure |
| Simulation | interne | 10 s | démonstration et développement uniquement |

Les **événements** (syslog, traps SNMP) et les **flux** (NetFlow) suivent leurs propres chemins, décrits en fin de chapitre : ce ne sont pas des mesures mais des faits ou des volumes.

### Ce que fait le point d'entrée commun

1. **Valider** : l'équipement existe et est supervisé, la clé de mesure est bien formée (`cpu.usage`, `disk.usage[C:]`), la valeur est un nombre fini, l'horodatage est plausible.
2. **Noter la qualité** : `GOOD`, `DEGRADED` ou `BAD`. Une mesure de mauvaise qualité est conservée (pour l'enquête) mais n'ouvre ni ne ferme aucune alerte.
3. **Stocker** dans `metric` (partition du mois en cours).
4. **Lever l'alerte de collecte** si l'équipement était tenu pour muet : la première mesure qui revient la résout.
5. **Faire évaluer les règles d'alerte** (chapitre 15).

### Le stockage et la rétention

- La table `metric` est **partitionnée par mois** ; les partitions des mois à venir sont créées à l'avance.
- Une tâche nocturne calcule les **agrégats horaires** (moyenne, minimum, maximum par heure), puis supprime les partitions brutes de plus de **30 jours** : une mesure n'est jamais supprimée avant d'avoir été agrégée.
- L'historique affiché est agrégé par la base selon la période demandée : le volume renvoyé reste borné, qu'on regarde une heure ou trois mois.

## L'agent

### Ce qu'il est

Un programme Python sans dépendance, installé comme service (systemd sous Linux, tâche planifiée sous Windows), qui tourne sous un compte sans privilège. Sa configuration (`agent.conf`) contient l'adresse du serveur, l'intervalle, le chemin du jeton et, si on le veut, les actions correctives autorisées. Son jeton est dans un fichier lisible par lui seul (droits 600 ou ACL Windows).

### Ce qu'il relève

- **Mesures**, à chaque cycle : `cpu.usage`, `memory.usage`, `memory.available`, `swap.usage`, `disk.usage[volume]`, `disk.free[volume]`, `system.uptime`, `system.processes`, `system.threads`, `net.up[interface]`, `availability`, et l'état des services suivis `service.up[nom]`.
- **Inventaire**, toutes les 5 minutes : système et version, matériel, top des processus (noms seulement, jamais la ligne de commande, qui contient souvent des mots de passe), services actifs, ports en écoute.
- **Journaux de sécurité**, si configurés : les tentatives d'authentification (`auth.log`, `secure`) et les journaux d'accès web, envoyés au module de sécurité des journaux.
- **Actions correctives** : il annonce les noms d'actions qu'il connaît et exécute celles que la plateforme lui demande (chapitre 15).

### Diagramme de séquence : un cycle de l'agent

```mermaid
sequenceDiagram
    autonumber
    participant Ag as Agent (serveur supervisé)
    participant AC as «control» AgentController
    participant Auth as «control» AgentAuthService
    participant MI as «control» MeasureIngestionService
    participant AE as «control» AlertEvaluationService
    participant RS as «control» RemediationService
    participant DB as «entity» Base PostgreSQL
    loop toutes les 60 secondes
        Ag->>Ag: relève processeur, mémoire, disques, réseau, services suivis
        Ag->>AC: POST /api/v1/agent/measures (Bearer jeton d'agent, 500 mesures au plus)
        AC->>Auth: authentifie (empreinte du jeton)
        alt jeton inconnu ou agent révoqué
            Auth-->>Ag: 401 (l'agent réessaie, puis signale)
        else agent actif
            Auth->>DB: note la dernière communication
            AC->>MI: ingest(équipement, mesures)
            activate MI
            MI->>MI: valide et note la qualité
            MI->>DB: INSERT metric (partition du mois)
            MI->>AE: évalue chaque mesure contre les règles
            AE-->>MI: alertes ouvertes / résolues
            MI-->>AC: bilan (enregistrées, alertes)
            deactivate MI
            AC-->>Ag: 200 (bilan)
        end
        opt toutes les 5 minutes
            Ag->>AC: POST /api/v1/agent/snapshot (inventaire, services, ports)
        end
        opt actions configurées
            Ag->>RS: POST /api/v1/agent/actions (noms d'actions connus)
            RS-->>Ag: exécutions en file (nom d'action seulement)
            Ag->>Ag: exécute la commande écrite localement, sans shell
            Ag->>RS: POST /api/v1/agent/actions/{id}/resultat (code, sortie)
        end
    end
```

*Séquence SD-04 — Cycle de l'agent. Toutes les communications partent de l'agent, sur une connexion HTTPS sortante.*

### Si l'agent se tait

`AgentWatchdogService` surveille la dernière communication de chaque agent actif. Au-delà du délai, il ouvre une **alerte de collecte** sur l'équipement (type `COLLECTION`), qui se résout seule à la mesure suivante. Si plusieurs équipements d'un même site se taisent ensemble, le regroupement en incidents n'en fait qu'un incident.

### Pourquoi un agent qui pousse

L'alternative était un serveur qui va interroger chaque machine (en SSH, WinRM ou par un agent qui écoute). L'agent qui pousse a été retenu (ADR 0006) parce que : aucun port entrant n'est ouvert sur les serveurs supervisés ; le pare-feu n'a qu'une règle sortante à prévoir ; un serveur derrière un NAT ou dans un autre réseau est supervisé sans configuration ; la charge du serveur ne croît pas avec le nombre de connexions à ouvrir.

## La collecte SNMP

```mermaid
sequenceDiagram
    autonumber
    participant Sch as «control» Planificateur (@Scheduled)
    participant SC as «control» SnmpCollectionService
    participant ST as «control» SnmpTargets
    participant Env as Environnement du serveur
    participant SN as «control» Snmp4jClient
    participant EQ as Équipement réseau
    participant MI as «control» MeasureIngestionService
    participant CA as «control» CollectionAlertService
    participant DB as «entity» Base PostgreSQL
    Sch->>SC: passage (verrou JobGuard : un seul à la fois)
    SC->>DB: configurations actives arrivées à échéance
    loop chaque équipement dû
        SC->>ST: cible SNMP (version, port, délai)
        ST->>Env: résout env:SNMP_COMMUNITY (au dernier moment)
        ST-->>SC: cible prête (secret jamais en base)
        SC->>SN: GET des OID des indicateurs
        SN->>EQ: requête SNMP (UDP 161, v2c ou v3)
        alt l'équipement répond
            EQ-->>SN: valeurs
            SN-->>SC: valeurs brutes
            SC->>SC: échelle, décalage, inversion de pourcentage
            SC->>MI: ingest(mesures)
            MI->>DB: INSERT metric + évaluation des règles
        else délai dépassé après les réessais
            SC->>CA: reportFailure(équipement)
            CA->>DB: alerte de collecte (une seule par équipement)
        end
        SC->>DB: prochaine échéance = maintenant + intervalle
    end
```

*Séquence SD-05 — Passage de la collecte SNMP. Un équipement en échec ne bloque jamais les autres.*

Chaque indicateur SNMP est décrit par une **définition de mesure** : un nom, une clé technique (`cpu.usage`), un OID, une unité et une transformation (échelle, décalage, inversion quand l'équipement donne le libre plutôt que l'occupé). Les modèles d'équipement préremplissent ces définitions pour les constructeurs courants.

## Les sondes sans agent

`ProbeService` exécute, à chaque passage, les sondes actives arrivées à échéance : chacune est retenue dans sa propre transaction sous verrou de ligne, son échéance suivante est fixée **avant** l'exécution (pas de rattrapage en rafale après une longue panne), puis son résultat est déposé comme mesure (`probe.up`, `probe.latency`, `probe.loss`, `probe.jitter`, `probe.tls.days_left`). Une sonde en échec ne bloque jamais les autres. Pour un équipement sans agent ni SNMP, ses sondes ICMP décident de sa joignabilité : il passe hors service après trois échecs consécutifs d'une de ses sondes, et ne revient en service que lorsqu'aucune n'est plus en échec (pas d'oscillation).

Une sonde qui ne peut pas conclure (ping interdit au processus du serveur, par exemple) rend un résultat **indéterminé** : ni en ligne ni en panne, rien n'est stocké.

## Le connecteur d'hyperviseur

À chaque passage, `HypervisorCollectionService` interroge le cluster Proxmox avec le jeton en lecture seule, met à jour les équipements (création sans doublon, reprise, marquage des disparus), les liens VM vers hôte, et dépose les mesures `hv.*` (`hv.cpu.usage`, `hv.memory.usage`, `hv.disk.usage`, `hv.net.in`, `hv.net.out`, `hv.power`, `hv.uptime`) par le point d'entrée commun. Alertes : une VM **éteinte après avoir tourné** ouvre une alerte (une VM jamais démarrée n'en ouvre pas) ; un hôte hors ligne ouvre la sienne et range dessous celles de ses VM ; un hyperviseur injoignable trois fois de suite ouvre une alerte de collecte sur les hôtes. Un jeton ou un certificat refusé n'ouvre **jamais** d'alerte sur les hôtes : c'est une erreur de configuration, pas une panne.

## Le proxy de site

Un bâtiment relié par une liaison fragile peut avoir un **proxy de collecte** (ADR 0047) : un seul jeton pour tous les équipements du site, et un tampon qui garde les mesures quand la liaison tombe. Au retour, le proxy rejoue son tampon par lots numérotés. Trois règles :

- **un tampon rejoué ne réveille personne** : une mesure plus ancienne que la fenêtre de fraîcheur est stockée sans être évaluée, sinon six heures de rattrapage ouvriraient six heures d'alertes pour une panne terminée ;
- **un lot n'échoue jamais en entier** pour une mesure fautive (trop vieille, ou visant un équipement d'un autre site) : elle est comptée et écartée, sinon le proxy renverrait le même lot sans fin ;
- **un rejeu du même lot** renvoie le premier bilan sans rien restocker (lot gardé dans `proxy_batch`).

## Les événements : syslog et traps SNMP

```mermaid
sequenceDiagram
    autonumber
    participant EQ as Équipement réseau
    participant R as «boundary» SyslogReceiver / SnmpTrapReceiver
    participant P as «control» SyslogParser / TrapDecoder
    participant I as «control» EventIntake
    participant Dir as «control» EventSourceDirectory (cache)
    participant W as Travailleur (file par source)
    participant N as «control» NetworkEventIngestionService
    participant M as «control» EventRuleMatcher
    participant EA as «control» EventAlertService
    participant DB as «entity» Base PostgreSQL
    EQ->>R: datagramme UDP (syslog 1514 ou trap 1162)
    R->>P: analyse (8 Kio au plus, contrôles retirés)
    P-->>R: événement décodé (sévérité, texte, OID)
    R->>I: submit(événement, adresse source)
    I->>Dir: adresse source = équipement inventorié ?
    alt source inconnue
        I-->>R: rejeté et compté (rien n'est stocké)
    else trop d'événements de cette source
        I-->>R: rejeté par le limiteur
    else accepté
        I->>W: dépose dans la file de cette source
        W->>N: traite dans l'ordre d'arrivée
        N->>DB: INSERT network_event
        N->>M: règles d'événements actives (cache)
        alt une règle s'ouvre
            M-->>N: OUVRIR
            N->>EA: open(équipement, règle)
            EA->>DB: alerte EVENT (une seule active par règle et équipement)
        else condition de retour
            M-->>N: RÉSOUDRE
            N->>EA: resolve(équipement, règle)
        end
    end
```

*Séquence SD-06 — Réception d'un message syslog ou d'un trap SNMP. Le thread du socket ne touche jamais la base : il lit, analyse et dépose dans une file.*

Les événements sont conservés 30 jours, purgés la nuit par lots (pas de suppression géante qui bloquerait la table après une avalanche de syslog).

## Les flux : NetFlow

```mermaid
sequenceDiagram
    autonumber
    participant RT as Routeur (exportateur NetFlow)
    participant NR as «boundary» NetFlowReceiver
    participant FS as «control» FlowSources (cache de l'inventaire)
    participant DEC as «control» NetFlowDecoder
    participant ACC as «control» FlowAccumulator (mémoire)
    participant OBS as «control» FlowObservations / ScanDetector
    participant FC as «control» FlowCollectionService
    participant TH as «control» NetworkScanListener (module threat)
    participant DB as «entity» Base PostgreSQL
    RT->>NR: paquet NetFlow v5 ou v9 (UDP 2055)
    NR->>FS: adresse source = équipement supervisé ?
    alt source inconnue ou plafond de paquets dépassé
        NR-->>RT: paquet jeté
    else accepté
        NR->>DEC: décode (gabarits v9 retenus, longueurs vérifiées)
        DEC-->>NR: enregistrements de flux
        NR->>ACC: additionne par conversation (source, destination, protocole, port)
        NR->>OBS: compte interlocuteurs et ports par adresse
    end
    loop chaque minute
        FC->>ACC: vide les compteurs de la minute
        FC->>DB: INSERT flow_bucket (totaux) et flow_aggregate (300 plus grosses conversations)
        FC->>OBS: balayage ou inondation dans la minute ?
        opt entropie élevée et compte au-delà du seuil
            OBS-->>TH: événement « balayage repéré »
            TH->>DB: alerte SECURITY (MITRE T1046 ou T1498)
        end
    end
```

*Séquence SD-07 — Réception et agrégation des flux NetFlow, détection de balayage. Les flux sont gardés 7 jours.*
