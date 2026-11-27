# La sécurité

Une plateforme de supervision voit tout le réseau, détient des identifiants SNMP et peut faire exécuter des actions sur des serveurs : c'est une cible de choix. La sécurité y est donc traitée comme une fonction, pas comme une option. Ce chapitre suit l'ordre d'une requête : qui es-tu, qu'as-tu le droit de faire, sur quoi, et comment le prouve-t-on après coup.

## S'authentifier

| Mécanisme | Comment il fonctionne |
| --- | --- |
| **Compte local** | mot de passe haché (BCrypt), 12 à 128 caractères, sans le nom du compte ; changement obligatoire à la première connexion d'un compte créé par un administrateur |
| **Jeton d'accès JWT** | signé en HMAC-SHA256, valable 15 minutes, joint à chaque requête ; un compte désactivé ou dont le rôle change perd l'accès tout de suite (son état est relu à chaque requête) |
| **Jeton de renouvellement** | dans un cookie `HttpOnly` et `Secure` (inaccessible au JavaScript), valable 8 heures, renouvelé à chaque usage ; si un ancien jeton est rejoué, toute la famille de sessions est révoquée (signe de vol) |
| **Double authentification** | code TOTP à six chiffres (RFC 6238) ; activation en trois temps pour ne pas s'enfermer dehors |
| **Annuaire LDAP / Active Directory** | l'annuaire vérifie le mot de passe ; le rôle vient des groupes ; aucun rôle par défaut (personne hors des groupes prévus n'entre) ; LDAP sans TLS refusé par défaut ; injections LDAP fermées |
| **OIDC** (Keycloak ou fournisseur du CRI) | connexion unique ; signature, émetteur et audience du jeton vérifiés |
| **Jetons d'API** | pour un outil tiers ; montrés une fois, seule l'empreinte est stockée ; ils portent les droits et le périmètre de leur propriétaire |

**Contre la force brute** : 10 tentatives de connexion par minute et par adresse au plus (Bucket4j), puis verrouillage du compte après 5 échecs, pour une durée qui double à chaque récidive (de 1 minute à 30 minutes). Les comptes d'annuaire sont aussi protégés, pour que la plateforme ne serve pas de bélier contre les comptes de l'école.

## Avoir le droit : rôles et périmètre

**Trois rôles**, cumulatifs :

| Rôle | Ce qu'il peut faire |
| --- | --- |
| Lecteur (`VIEWER`) | tout consulter dans son périmètre : tableau de bord, équipements, historique, alertes, incidents, rapports |
| Opérateur NOC (`NOC_OPERATOR`) | en plus : prendre en charge, assigner, résoudre une alerte ; planifier une maintenance ; lancer ou approuver une action corrective ; confirmer une cause |
| Administrateur (`ADMIN`) | en plus : inventaire, collecte, règles, découverte, astreinte, comptes, jetons, hyperviseurs, pages de statut, approbation des redémarrages de VM |

Chaque point d'entrée de l'API porte son contrôle de rôle (`@PreAuthorize`) : masquer un bouton dans l'interface n'est qu'un confort, le serveur refuse de toute façon.

**Le périmètre par site** (ADR 0018) : un compte peut être limité à certains sites. Le filtre s'applique **à chaque requête** et à chaque liste (équipements, alertes, incidents, flux, journaux de sécurité, cause racine) ; un objet hors périmètre répond « introuvable » plutôt que « interdit », pour ne pas révéler qu'il existe. Garde-fous administratifs : on ne se retire pas ses propres droits, le dernier administrateur actif ne peut être ni rétrogradé ni désactivé, et tout changement de droits ou de mot de passe ferme les connexions de la personne concernée.

## Des chaînes de sécurité séparées pour les machines

Les machines ne se connectent jamais comme des utilisateurs. Quatre chaînes Spring Security distinctes, chacune avec son jeton :

| Qui | Route | Jeton | Ce qu'il ouvre |
| --- | --- | --- | --- |
| Utilisateur, outil tiers | `/api/v1/**` | JWT ou jeton d'API | selon le rôle et le périmètre |
| Agent | `/api/v1/agent/**` | jeton propre à l'agent (empreinte en base) | uniquement les envois et relevés de **son** équipement |
| Agent qui s'inscrit | `/api/v1/agent/enroll` | jeton d'inscription `tdic1e_` | uniquement l'inscription, dans les limites du jeton |
| Proxy de site | `/api/v1/proxy/**` | jeton du proxy | uniquement les mesures des équipements **de son site** |

Un jeton d'inscription n'ouvre pas l'envoi de mesures ; un jeton d'agent ne permet pas de s'inscrire ; un jeton de proxy volé dans un local technique ne permet pas d'écrire sur tout le campus.

## Les secrets

- **Aucun secret dans la base, dans Git, dans les journaux ou dans les réponses de l'API.** Un identifiant SNMP, un jeton Proxmox, l'adresse d'un webhook ou le jeton d'un bot Telegram sont stockés sous forme de **référence** `env:NOM` ; la valeur vit dans l'environnement du serveur et n'est lue qu'au moment de l'appel.
- **Un jeton n'est affiché qu'une seule fois**, à sa création ; la base n'en garde que l'empreinte SHA-256. La recherche se fait par empreinte dans un index, et les comparaisons sensibles (communauté SNMP des traps) se font **en temps constant**, pour que le temps de réponse ne trahisse rien.
- Les messages d'erreur citent la référence d'un secret, jamais sa valeur.

## Ce qui entre par le réseau

- **Sources des datagrammes** : un syslog, un trap ou un flux NetFlow n'est accepté que d'une adresse d'équipement inventorié ; tout le reste est jeté sans être stocké, puis compté.
- **Débit** : limiteurs par source (événements, flux) et par adresse (connexion, inscription).
- **Expressions régulières** des règles d'événements : longueur bornée et budget de calcul contre le ReDoS.
- **Sondes et connecteurs** : garde anti-SSRF (`ProbeTargetGuard`) qui refuse la machine du serveur et les services de métadonnées ; résolution DNS faite une fois et vérifiée, redirections jamais suivies, réponses bornées, certificats et noms d'hôte toujours vérifiés.
- **Données reçues** : caractères de contrôle retirés, longueurs bornées (pas d'injection dans les journaux ni dans l'interface) ; cellules d'export CSV neutralisées contre l'injection de formules.

## Les actions sur les machines

C'est le point le plus sensible, d'où plusieurs barrières empilées (chapitre 15) : le serveur ne transmet qu'un **nom**, la commande est écrite **sur la machine** ; lancement **sans shell** ; règles sudo limitées à la **commande exacte** ; agent sous un compte sans privilège, service durci (système en lecture seule, pas d'élévation de privilèges sauf complément explicite pour sudo) ; approbation imposée au-delà d'une fréquence ; jamais sur un équipement réseau ; redémarrage de VM avec un second jeton au droit limité et l'approbation d'un autre administrateur.

## Prouver après coup : l'audit

Chaque action sensible (connexion, échec de connexion, création, modification, suppression, prise en charge, action corrective, décision d'inscription, approbation) écrit une entrée dans `audit_entry`, **dans la même transaction** que l'action : une action annulée ne laisse pas de trace trompeuse, une action validée laisse toujours la sienne. Le journal est **inaltérable** : un déclencheur PostgreSQL refuse toute modification d'une entrée existante. Les détails sont nettoyés (jamais de mot de passe ni de jeton). Le journal se consulte et s'exporte en CSV par les administrateurs.

## La sécurité du parc : surveiller les journaux

Le module `threat` surveille aussi la sécurité **des serveurs supervisés**, à partir des journaux envoyés par l'agent :

- **attaques dans les requêtes web** : signatures à score cumulé, sur le principe de l'OWASP Core Rule Set (injection SQL, traversée de répertoires, injection de commandes…) ;
- **forme inhabituelle de requête** : régression logistique sur les suites de trois caractères, qui reconnaît une charge utile qu'aucune signature ne couvre ;
- **force brute et balayage** : comptage par adresse sur une fenêtre de temps ;
- **comportement inhabituel** d'un compte ou d'un serveur, sur une fenêtre longue (attaque patiente, compte volé qui ne produit aucun échec) ;
- **repères MITRE ATT&CK** (T1190, T1059, T1110, T1078, T1595.003, T1046, T1498) pour parler la langue des équipes de sécurité.

Ces lignes contiennent des données personnelles (adresse, compte visé) : elles sont gardées 30 jours, puis purgées.
