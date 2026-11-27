# Comment l'utilisateur s'en sert

Ce chapitre suit les trois rôles dans leur travail réel, écran par écran. Les captures ont été
prises sur l'instance de démonstration en marche le 27 novembre 2026 (un poste Windows réel avec
l'agent installé, et des équipements de démonstration dont les mesures sont simulées). Le menu de
gauche est le même pour tous ; ce qu'on y voit et ce qu'on peut y faire dépendent du rôle et des
sites confiés.

## Se connecter

![Écran de connexion](../images/ecrans/00-connexion.png)

1. **Avec le compte de l'école**, si le bouton est affiché (OIDC) : le rôle vient de l'annuaire du
   CRI. Sinon, avec le nom d'utilisateur et le mot de passe donnés par un administrateur.
2. **À la première connexion**, la plateforme impose de remplacer le mot de passe donné par un mot de
   passe personnel d'au moins 12 caractères, qui ne contient pas le nom du compte. Rien d'autre n'est
   accessible avant.
3. **Si la double authentification est active**, un champ demande le code à six chiffres de
   l'application du téléphone.
4. Après plusieurs erreurs, le compte est bloqué 1, 2, 4… jusqu'à 30 minutes : il suffit d'attendre.
5. La session dure au plus 8 heures, rechargements compris ; **Se déconnecter** la ferme aussitôt.

## Le lecteur : savoir où l'on en est

Le lecteur (direction, enseignants, stagiaires) consulte tout, ne modifie rien.

### Le tableau de bord et le mur

![Tableau de bord](../images/ecrans/01-tableau-de-bord.png) ![Mur du NOC](../images/ecrans/02-mur.png)

**Tableau de bord** (à gauche) : en haut, le bandeau critique (« Aucune alerte critique ») et la
personne d'astreinte ; puis les compteurs (équipements, normaux, avertissements, critiques, hors
service, sans données) ; la **carte du parc**, un hexagone par équipement coloré par son état ; les
problèmes par sévérité ; les équipements les plus chargés (processeur, mémoire, disque). La page se
met à jour **en direct** : une alerte qui s'ouvre fait changer la carte sans recharger.

**Mur NOC** (à droite) : la même information en plein écran sur fond sombre, pour l'écran de la salle
d'exploitation, avec l'heure, le statut « En direct », et une rotation automatique entre les vues
(« 30 s par vue »). **Mes vues** permet de composer son propre tableau de bord avec les blocs utiles.

### Un équipement et son historique

![Liste des équipements](../images/ecrans/03-equipements.png) ![Fiche et historique d'un équipement](../images/ecrans/17-historique.png)

**Parc > Équipements** : chaque carte donne l'état, le type, l'adresse, le site et les dernières
valeurs de processeur, mémoire et disque. Les boutons ouvrent l'historique, la collecte, les sondes
ou le modèle. La **fiche** (à droite, ici le poste Windows réel « Bouba ») montre les onglets par
famille d'indicateurs, la période (1 heure à 90 jours), les **prévisions** de saturation du disque et
de la mémoire (« pas assez de données, il faut 3 jours »), les dernières valeurs, l'inventaire du
poste (système, processeur, mémoire) et les processus les plus gourmands.

### Les alertes et les incidents

![Liste des alertes](../images/ecrans/04-alertes.png) ![Incidents](../images/ecrans/05-incidents.png)

**Supervision > Alertes** : sévérité, équipement, message, état (ouverte, prise en charge, résolue,
archivée), personnes assignées, date. Le message dit toujours **pourquoi** : « Anomalie — Trafic
entrant Wi-Fi au-dessus de sa plage habituelle (… pour une plage de … à …) », « Collecte : l'agent ne
communique plus depuis 95 min ». Des filtres par état, sévérité et « en cours seulement ».
**Incidents** (à droite) regroupe les alertes d'un même fait : « 29 alertes » sur le même poste en
une seule ligne, avec sa durée et le bouton qui ouvre le détail.

Le détail d'une alerte donne sa **chronologie** (ouverture, notifications, prise en charge,
commentaires, escalade, résolution), son **diagnostic** (causes probables classées, avec leurs
preuves), les **mesures liées**, l'**impact** et, pour un incident, le **post-mortem**.

### Les autres écrans de consultation

- **Topologie** : le graphe des dépendances entre équipements ; un clic sur un équipement montre
  l'impact de sa panne.
- **Trafic** : les plus gros émetteurs, destinations, ports et conversations vus par NetFlow.
- **Événements** : les messages syslog et traps reçus, filtrés par équipement et sévérité.
- **Sécurité** et **Sécurité des postes** : voir plus bas.
- **Rapports** : disponibilité, SLA et incidents d'une période, par site, en PDF ou CSV.
- **Indicateurs** et **Risque de panne** : voir plus bas.

## L'opérateur NOC : traiter les alertes, tenir le parc

### Traiter une alerte, pas à pas

1. **Être prévenu** : par courriel, Telegram, Teams ou Slack selon **Mes notifications**, ou en voyant
   l'écran changer. La personne d'astreinte est prévenue en premier.
2. **Prendre en charge** : depuis la liste des alertes, ou depuis Telegram (« Je prends »). L'alerte
   passe « prise en charge » et les collègues voient qu'elle est traitée. Si un collègue l'a prise
   une seconde avant, la liste se recharge et le dit.
3. **Comprendre** : ouvrir **Diagnostic**. La première cause proposée est la plus forte, avec sa
   preuve (« linkDown sur le port Gi0/12 du routeur de cœur, 50 s avant »). **Cause racine** descend la
   chaîne des dépendances jusqu'à la panne la plus en amont. **Impact** dit ce qui tombe avec.
4. **Agir** : sur l'équipement ; ou, si une **action corrective** est prévue pour cette règle,
   l'approuver d'un clic (l'agent l'exécute, la plateforme vérifie ensuite que la mesure est revenue
   à la normale).
5. **Résoudre** avec un commentaire. Pour une alerte de seuil, ce n'est souvent pas nécessaire : elle
   se résout seule au retour à la normale.
6. **Dire quelle était la vraie cause** : confirmer la cause dans le diagnostic, ou répondre « aucune
   de ces causes ». C'est ce qui apprend à la plateforme à mieux classer.

Une alerte critique non prise en charge au bout de 10 minutes (30 minutes pour les autres) est
**escaladée** aux administrateurs ; avec un planning d'astreinte, la chaîne principal → secondaire
passe avant.

### Écrire une règle d'alerte

![Règles d'alerte](../images/ecrans/06-regles.png)

**Règles** liste les règles : condition (`cpu.usage > 90 (retour à 80)`), confirmation (combien de
temps le dépassement doit durer), portée, état. Pour en créer une, la fenêtre propose :

- l'**indicateur**, le **sens** et le **seuil**, avec un **seuil de retour** plus bas pour que l'alerte
  ne clignote pas ;
- ou la case **Seuil adaptatif**, qui remplace le seuil fixe par la normale apprise de chaque
  équipement à chaque heure ;
- la **confirmation** (par exemple 300 s), la **sévérité**, la **portée** (tous les équipements, des
  sites ou des équipements choisis) ;
- **Seuils proposés** : trois valeurs tirées de ce que le parc a vraiment mesuré, chacune avec le
  nombre d'alertes qu'elle aurait ouvertes le mois dernier ;
- **Tester la règle** : la rejouer sur l'historique avant de l'activer ;
- **Action corrective** : le nom d'une action déclarée sur les machines, en mode automatique ou sur
  approbation.

### Tenir l'inventaire et la collecte

- **Ajouter un équipement** : code d'inventaire, nom, adresse de gestion, site, type, statut, dans une
  fenêtre ; ou **Import CSV** (vérification ligne par ligne avant toute création) ; ou **Découverte**
  d'une plage d'adresses autorisée, puis import des équipements trouvés.
- **Collecte** d'un équipement : choisir agent ou SNMP, la version SNMP (v2c ou v3), la référence de
  la communauté ou des mots de passe (`env:…`), l'intervalle, les OID ; **Tester** affiche ce que
  l'équipement répond. Un **modèle d'équipement** (par exemple « commutateur Cisco ») pose tout cela en
  une fois.
- **Sondes** : ICMP, TCP, HTTP(S), certificat TLS, DNS, pour superviser un site web ou un service sans
  agent.
- **Maintenances** : déclarer une période pour un équipement ou un site ; aucune alerte ne s'y ouvre
  et aucune notification ne part.

### Ses propres réglages

- **Mes notifications** : les canaux (courriel, Telegram, Teams, Slack, webhook) et la sévérité
  minimale reçue.
- **Double authentification** : préparer, scanner le QR code, confirmer par un premier code.
- **Lier Telegram** : un code à six caractères, valable 10 minutes, à envoyer au bot (`/lier CODE`).
- **Jetons d'API** : pour un script qui lit la plateforme ; le jeton n'est montré qu'une fois.

### L'astreinte

![Astreinte](../images/ecrans/10-astreinte.png)

**Astreinte** montre qui est de garde maintenant, mes gardes des 60 prochains jours, et l'agenda des
30 prochains jours avec le principal et le secondaire de chaque jour (ici, aucun planning n'est encore
configuré sur l'instance de démonstration).

## L'administrateur : comptes, droits, réglages

### Comptes, rôles et périmètres

![Utilisateurs](../images/ecrans/13-utilisateurs.png)

**Utilisateurs** : créer un compte (nom, courriel, rôle) — la personne devra changer son mot de
passe provisoire à la première connexion — ; **changer le rôle** ; **désactiver** ;
**réinitialiser le mot de passe** ; affecter des **sites** (le compte ne voit plus que ceux-là).
Changer le rôle ou désactiver un compte **ferme aussitôt toutes ses sessions** : un droit retiré ne
survit pas dans un onglet resté ouvert. Couper la double authentification d'une personne qui a perdu
son téléphone se fait par l'API (`DELETE /api/v1/auth/double-authentification/comptes/{id}`), pas
encore depuis cet écran. Chaque geste est audité.

### Inscrire les agents d'un parc

![Inscription des agents](../images/ecrans/12-inscription-agents.png)

**Inscription des agents** : créer un **jeton d'inscription** pour une vague (nom, site des machines,
type d'équipement créé, validité en jours, nombre maximal de machines, plages d'adresses autorisées,
mode **automatique** ou **sur approbation**). Le jeton n'est montré qu'une fois ; il est remis au
déploiement Ansible ou au script d'installation. Chaque machine qui s'inscrit reçoit son propre jeton
personnel ; en mode « sur approbation », elle attend qu'un administrateur l'accepte. La liste des
jetons montre leur usage (« 1 / 10 ») et permet de les **révoquer**.

### La sécurité du parc

![Sécurité](../images/ecrans/08-securite.png) ![Sécurité des postes](../images/ecrans/09-securite-postes.png)

**Sécurité** (à gauche) : attaques repérées, formes inhabituelles, échecs d'authentification,
requêtes en erreur, adresses distinctes ; les adresses les plus actives, les équipements visés, les
**techniques MITRE ATT&CK** reconnues et les dernières lignes retenues. **Sécurité des postes** (à
droite, l'EDR léger) : les postes surveillés avec la date de leur ligne de base et leur dernier
rapport, et les **constats** à examiner. Un constat se classe **Légitime** (installation voulue : il
ne reviendra plus) ou **Malveillant** (il reste visible pour l'enquête). Sur la capture, le poste réel
« Bouba » est surveillé depuis 13 h 41 sans aucun constat ouvert.

### Les autres réglages

- **Canaux** : l'état de chaque canal de notification, l'essai d'un canal, la file des envois avec
  leurs tentatives et erreurs, la relance d'un envoi échoué.
- **Rapports planifiés** : un rapport quotidien, hebdomadaire ou mensuel envoyé en PDF à une liste de
  destinataires, pour des sites choisis.
- **Pages de statut** : composer une page (composants rattachés à des sondes, équipements ou
  alertes), la rendre interne ou publique, publier un incident et ses mises à jour.
- **Plannings d'astreinte**, **Hyperviseurs** (connecteur Proxmox, actions sur les VM approuvées),
  **Règles d'événements** (syslog et traps vers alertes, avec banc d'essai), **Modèles d'équipement**,
  **Corrélations apprises** (accepter ou refuser les paires proposées).

### Rendre compte et prouver

![Indicateurs de service](../images/ecrans/15-indicateurs.png) ![Risque de panne](../images/ecrans/16-risques.png)

**Indicateurs** (à gauche) : le **MTTA** (délai médian de prise en charge) et le **MTTR** (délai médian
de résolution) sur 7, 30 ou 90 jours, la part des prises en charge dans l'objectif de 15 minutes, la
tendance par semaine, le détail par sévérité, par site et par opérateur. **Risque de panne** (à
droite) : les équipements classés par probabilité de panne dans les 24 heures, avec le « pourquoi »
en clair (« disque jusqu'à 86 % en 24 h ») et la **fiche du modèle** : jours d'apprentissage, pannes
observées, AUC et score de Brier de la dernière semaine — affichés même quand ils sont vides ou
mauvais.

![Journal d'audit](../images/ecrans/14-audit.png) ![Rapports](../images/ecrans/11-rapports.png)

**Journal d'audit** (à gauche) : chaque action sensible, avec sa date UTC, son auteur, l'action, la
cible, le détail et l'identifiant de corrélation ; filtres par période, utilisateur, action et type
de cible ; **export CSV**. **Rapports** (à droite) : le type (disponibilité, SLA, incidents), la
période (raccourcis « aujourd'hui », « 7 derniers jours »…), le site, puis **Produire le rapport**.

## Ce qu'il faut faire quand…

| Situation | Geste |
| --- | --- |
| une alerte arrive la nuit | « Je prends » sur Telegram, puis « Diagnostic » |
| un serveur et ses voisins tombent ensemble | traiter l'**alerte racine** (le plus en amont) ; les autres se ferment avec elle |
| une alerte clignote | elle est marquée **instable** et ne notifie plus ; relever le seuil de retour ou la confirmation de la règle |
| une maintenance est prévue | la déclarer **avant** dans **Maintenances** ; vérifier l'**impact** de l'équipement |
| un disque va se remplir | la carte **Prévision** de l'historique donne la date et l'heure du pic |
| un poste montre un constat de sécurité | l'examiner dans **Sécurité des postes**, le classer légitime ou malveillant |
| un nouvel agent n'apparaît pas | **Inscription des agents** : jeton expiré, épuisé, plage refusée ou machine en attente d'approbation |
| une notification n'est pas arrivée | **Canaux** : la file montre la tentative et son erreur, et permet de relancer |
