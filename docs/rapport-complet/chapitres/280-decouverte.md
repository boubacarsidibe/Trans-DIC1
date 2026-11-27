# La découverte : trouver ce qui existe

Découvrir, c'est laisser la plateforme trouver elle-même ce qu'on n'a pas encore saisi. Trans-DIC1 découvre à cinq niveaux, du plus large au plus fin. Une règle est commune à tous : **la plateforme propose, l'administrateur décide**. Rien n'entre dans l'inventaire ni dans la topologie sans un geste humain, sauf ce que le connecteur d'hyperviseur lit d'une source qui fait autorité (le cluster lui-même).

| Niveau | Ce qui est découvert | Comment | Résultat |
| --- | --- | --- | --- |
| Réseau | équipements d'une plage d'adresses | SNMP sur chaque adresse | candidats, importés après choix |
| Interfaces | ports d'un équipement SNMP | IF-MIB, une fois par heure | interfaces suivies (débit, erreurs, état) |
| Voisinage | qui est branché sur quel port | LLDP-MIB, une fois par heure | propositions de liens de topologie |
| Services | services actifs et ports ouverts d'un serveur | l'agent, toutes les 5 minutes | services suivis en un clic |
| Virtualisation | hôtes, VM et conteneurs d'un cluster | API Proxmox | équipements créés et liés à leur hôte |

## Découverte d'une plage d'adresses

**Ce que l'on renseigne** : une plage au format CIDR (par exemple `192.0.2.0/28`), la **référence** de l'identifiant SNMP à essayer (`env:SNMP_COMMUNITY_LAB`, jamais la valeur elle-même) et, en SNMPv3, l'identité de sécurité.

**Les garde-fous**, parce qu'interroger un réseau n'est pas anodin :

- seules les plages incluses dans une liste **autorisée par l'exploitation** (`DISCOVERY_ALLOWED_RANGES`) sont acceptées : un administrateur ne peut pas scanner un réseau qui n'est pas le sien ;
- 256 adresses au plus par recherche, 8 interrogations en parallèle, 1 seconde par adresse, 5 minutes au plus au total ;
- une seule recherche à la fois, chacune tracée dans l'audit ;
- l'analyse de la plage se fait sans résolution DNS, et seules les adresses d'hôtes sont parcourues (ni l'adresse du réseau ni celle de diffusion).

**Ce qui est lu sur chaque adresse** : `sysName` (`1.3.6.1.2.1.1.5.0`), `sysDescr` (`1.3.6.1.2.1.1.1.0`) et `sysObjectID` (`1.3.6.1.2.1.1.2.0`), qui disent le nom, la description (système, version) et le constructeur. Une adresse déjà inventoriée est signalée comme telle.

```mermaid
sequenceDiagram
    autonumber
    actor A as Administrateur
    participant UI as «boundary» Interface web
    participant DC as «control» DiscoveryController
    participant DS as «control» DiscoveryService
    participant SN as «control» SnmpClient (SNMP4J)
    participant EQ as Équipements de la plage
    participant IMP as «control» EquipmentImportService
    participant DB as «entity» Base PostgreSQL
    A->>UI: plage 192.0.2.0/28 + référence de l'identifiant SNMP
    UI->>DC: POST /api/v1/decouverte
    DC->>DS: start(cidr, référence)
    alt plage hors des plages autorisées ou recherche déjà en cours
        DS-->>DC: refus (400 / 409)
    else acceptée
        DS->>DB: INSERT discovery_scan (EN_COURS) + audit
        DC-->>UI: 202 Accepted (identifiant de la recherche)
        par 8 adresses à la fois
            loop chaque adresse d'hôte de la plage
                DS->>SN: GET sysName, sysDescr, sysObjectID
                SN->>EQ: requête SNMP (UDP 161)
                alt l'équipement répond
                    EQ-->>SN: valeurs
                    SN-->>DS: réponse
                    DS->>DB: INSERT discovery_candidate
                else délai dépassé
                    SN-->>DS: rien
                end
            end
        end
        DS->>DB: discovery_scan TERMINÉE
    end
    loop tant que la recherche est en cours
        UI->>DC: GET /api/v1/decouverte/{id}
        DC-->>UI: état et candidats trouvés
    end
    A->>UI: coche les candidats à garder
    UI->>IMP: POST /api/v1/equipements/import/apercu (CSV)
    IMP-->>UI: lignes valides, erreurs, déjà connues
    A->>UI: confirme l'import
    UI->>IMP: POST /api/v1/equipements/import
    IMP->>DB: INSERT equipment (une transaction) + audit
```

*Séquence SD-03 — Découverte d'une plage d'adresses en SNMP, puis import des candidats retenus. La recherche est asynchrone : l'interface interroge son état jusqu'à la fin.*

## Découverte des interfaces (IF-MIB)

Une fois un équipement en collecte SNMP, ses **interfaces** sont découvertes automatiquement, en deux temps qui n'ont pas le même coût :

1. **Découverte**, une fois par heure (et au premier passage) : parcours de la table des interfaces (`ifName`, `ifDescr`, `ifType`, `ifHighSpeed`, `ifAdminStatus`, `ifOperStatus`, `ifAlias`). Chaque interface devient une ligne `equipment_interface`.
2. **Relevé**, à chaque passage : lecture directe des compteurs des interfaces connues (octets, erreurs, rejets), par paquets d'OID, puis calcul du débit par différence avec le relevé précédent.

Les mesures portent le nom de l'interface en instance (`net.in[Gi0/1]`, `net.errors.in[Gi0/1]`), comme l'agent pour ses disques (`disk.usage[C:]`). Un port qui passe à l'état « down » alors qu'il est administrativement actif est une panne visible.

## Découverte du voisinage (LLDP)

Une fois par heure, la table LLDP de chaque équipement SNMP est lue : pour chaque port, le nom, le port et l'adresse de gestion de l'équipement d'en face. `NeighbourService` rapproche ce voisin de l'inventaire (par nom, puis par adresse) et en fait une **proposition** de lien, affichée sur l'écran Topologie avec son origine. L'administrateur **accepte** (un lien ordinaire est créé) ou **écarte** (la proposition ne revient plus). Le repère de temps de la table LLDP, qui change à chaque réapparition du voisin, n'est jamais pris pour une identité : un câble rebranché ne crée pas un voisin de plus.

## Découverte des services par l'agent

L'agent (version 2.2 et plus) ajoute à son inventaire, toutes les 5 minutes :

- les **services actifs** : `systemctl list-units --type=service --state=running` sous Linux, l'API du gestionnaire de services (`EnumServicesStatusExW`) sous Windows ;
- les **ports TCP en écoute** : `/proc/net/tcp` et `tcp6` sous Linux, `GetExtendedTcpTable` sous Windows.

La fiche de l'équipement les affiche, sans les services système bruyants (liste d'exclusion réglable : `systemd-*`, `getty@*`…). Un bouton **« Suivre »** crée un service supervisé de type `AGENT_SERVICE` : à son passage suivant, l'agent lit la liste des services suivis de son équipement et remonte leur état dans la mesure `service.up[nom]`, **sans que sa configuration soit modifiée sur la machine**. Le serveur ne transmet que des noms, validés par le même motif que l'agent ; l'agent ne fait qu'interroger l'état d'un service, il n'exécute rien de ce qu'il reçoit. Si le service s'arrête, une règle « Service arrêté » ouvre une alerte.

## Découverte par l'hyperviseur

Le connecteur Proxmox (chapitre 14) lit à chaque passage tous les hôtes et invités du cluster. Chaque hôte devient un équipement de type serveur, chaque VM ou conteneur un équipement de type machine virtuelle, **sans doublon** : l'identifiant de l'hyperviseur (`qemu/101`, `node/pve-01`) et l'UUID SMBIOS de la VM (qui distingue une VM recréée reprenant le même numéro) servent de clé, et un équipement déjà inventorié à la même adresse est repris. Le lien VM vers hôte est posé dans la topologie et déplacé quand la VM migre. Une VM supprimée du cluster n'est pas effacée : elle est **marquée**, son historique reste.

## Une fois découvert, que se passe-t-il ?

1. L'équipement est dans l'inventaire, rattaché à un site, visible des comptes qui ont ce site dans leur périmètre.
2. On **choisit son mode de collecte** (agent, SNMP, sondes) ; un modèle d'équipement peut préremplir indicateurs, règles et sondes.
3. Les premières mesures arrivent ; l'équipement passe « En service ». S'il se tait, une **alerte de collecte** s'ouvre et le fait passer « Hors service ».
4. Les **règles d'alerte** qui portent sur tous les équipements, sur son site ou sur lui s'appliquent dès sa première mesure.
5. Ses liens de topologie (saisis, LLDP acceptés, hyperviseur) lui permettent d'être regroupé avec son amont en cas de panne et d'apparaître dans l'analyse d'impact.
