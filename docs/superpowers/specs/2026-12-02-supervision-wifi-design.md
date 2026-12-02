# Supervision du Wi-Fi : voir la qualité ressentie et relancer après une coupure de courant

- Date : 2026-12-02
- Statut : proposé
- Demande : CRI (les élèves se plaignent sans cesse du Wi-Fi ; après une coupure de courant, le Wi-Fi
  ne revient pas tout seul)
- Touche : ADR 0019 (sondes actives), ADR 0022 (modèles d'équipement), ADR 0050 et 0057 (actions
  correctives), ADR 0055 (connecteur d'hyperviseur, dont on reprend le patron), ADR 0018 (périmètre
  par site), ADR 0026 (page de statut), ADR 0025 (astreinte)
- Décision d'architecture : ADR 0062 « Supervision du Wi-Fi »

## Pourquoi

Deux plaintes reviennent au CRI :

1. **« Le Wi-Fi est mauvais. »** Aujourd'hui, personne ne peut dire où, quand, ni pourquoi. Les
   plaintes arrivent sans preuve, le CRI ne peut ni les confirmer ni justifier un achat de bornes.
2. **« Après une coupure de courant, le Wi-Fi ne revient pas. »** Le courant revient, mais les
   bornes restent muettes jusqu'à ce que quelqu'un passe les relancer. La cause habituelle est l'ordre
   de démarrage : les bornes redémarrent avant le contrôleur, avant que le commutateur PoE ou le DHCP
   soient prêts, et restent bloquées.

La plateforme ne peut pas améliorer le signal radio. Elle peut **mesurer** ce que vit un élève,
**montrer** où et quand ça se dégrade, **détecter** qu'après un retour de courant une borne n'est pas
revenue, et **la relancer** sans déplacement.

## Ce qui existe déjà

- Le type d'équipement `WIFI_ACCESS_POINT` et la catégorie de modèle `ACCESS_POINT`.
- Le modèle `ubiquiti-unifi-ap` (ADR 0022) : clients du premier réseau, CPU, mémoire, uptime, règle
  « point d'accès saturé » (> 60 clients). OID **non vérifiés** sur le matériel de l'EPT.
- Le modèle `apc-ups` : tension d'entrée, batterie, autonomie.
- Les traps `coldStart` et `warmStart` sont décodés (`TrapDecoder`) et déjà pris en compte par le
  diagnostic comme signe de redémarrage.
- Les sondes ICMP, TCP, HTTP(S) lancées depuis le serveur (ADR 0019).
- L'agent Python (Linux et Windows) ; sous Windows il reconnaît déjà les interfaces Wi-Fi.
- Les actions correctives avec approbation, vérification et limite de fréquence (ADR 0050, 0057).
  **L'ADR 0057 interdit toute action corrective sur un routeur, un commutateur ou une borne Wi-Fi.**
- Le connecteur d'hyperviseur (ADR 0055) : port et adaptateurs, jeton en `env:…`, garde anti-SSRF,
  second jeton distinct pour l'alimentation, toujours sous approbation.
- Les sites (ADR 0018) et la page de statut publique (ADR 0026).

## Objectifs

1. **Mesurer la qualité ressentie** depuis la place d'un élève : se connecter, obtenir une adresse,
   résoudre un nom, joindre l'ENT, avec le temps de chaque étape, la force du signal, la latence et
   les pertes.
2. **Lire l'état des bornes** auprès du contrôleur Wi-Fi : borne connectée ou non, clients, canal,
   occupation du canal, uptime.
3. **Reconnaître un retour de courant** sur un site et vérifier, quelques minutes après, que chaque
   borne du site est revenue.
4. **Relancer une borne restée bloquée**, par son contrôleur, dans un cadre strict.
5. **Montrer** le Wi-Fi par site et par zone : un écran pour le CRI, une ligne par bâtiment sur la
   page de statut pour les élèves.
6. **Donner un rapport** des zones et des heures où le Wi-Fi est saturé ou mauvais, pour justifier
   des achats.

## Non-objectifs

- Régler la radio (puissance, canaux, bandes) depuis Trans-DIC1 : cela reste dans le contrôleur.
- Faire une carte de couverture (heatmap sur plan) : il faudrait les plans des bâtiments et un relevé
  terrain.
- Localiser ou suivre les élèves : aucune adresse MAC ni nom de client n'est conservé.
- Recevoir les plaintes des élèves dans la plateforme (formulaire) : possible plus tard, hors de ce
  travail.
- Couper et rallumer un port PoE de commutateur : écarté dans ce travail (voir Approches), gardé en
  limite documentée.

## Anti-objectifs (ce qui serait un échec même si ça marche)

- Une relance automatique qui coupe un commutateur ou un routeur, ou qui relance en boucle une borne
  en panne matérielle.
- Réveiller l'astreinte à chaque coupure de courant alors que tout revient seul.
- Conserver des données personnelles des élèves (MAC, noms d'appareil, historique de connexion).
- Une page de statut « Wi-Fi vert » alors que les élèves ne peuvent pas se connecter : l'état public
  doit venir des capteurs, pas seulement de « la borne répond au ping ».
- Un module réservé à une seule marque, sans voie de repli si le CRI a autre chose qu'UniFi.

## Contraintes

- La marque des bornes et du contrôleur n'est **pas encore confirmée** par le CRI (question Q13). Le
  modèle UniFi existe ; la conception doit fonctionner en SNMP seul pour toute marque, et brancher un
  contrôleur par adaptateur.
- Pas de Docker ni de virtualisation sur le poste de développement : pas de contrôleur réel ici. Les
  tests s'appuient sur des réponses JSON enregistrées et un faux serveur HTTP local.
- Aucune donnée personnelle conservée (voir anti-objectifs).
- Secrets en `env:…`, jamais en base ; garde anti-SSRF sur l'adresse du contrôleur (comme l'ADR
  0055).
- Périmètre par site (ADR 0018), découpage en modules vérifié par ArchUnit.

## Approches envisagées

| | Approche | Ce qu'elle coûte | Ce qu'elle donne |
| --- | --- | --- | --- |
| A | **SNMP seul** sur les bornes (modèles d'équipement) et ping | Presque rien, déjà en place | « La borne répond » et un nombre de clients. Ne dit rien de ce que vit l'élève, ne relance rien. |
| B | **Capteurs Wi-Fi** : l'agent existant sur un petit boîtier (Raspberry Pi) posé dans une salle, qui se connecte réellement au Wi-Fi et mesure chaque étape | Un collecteur dans l'agent, quelques boîtiers à ~50 € | La qualité ressentie, par zone, indépendante de la marque. C'est la seule preuve qui parle comme un élève. |
| C | **Connecteur de contrôleur** (UniFi d'abord), sur le patron du connecteur d'hyperviseur | Un port, un adaptateur, un jeton | L'état de chaque borne vu par celui qui la gère, et une relance propre par l'API du contrôleur. |
| D | **Coupure PoE** du port de commutateur (SNMP SET, POWER-ETHERNET-MIB, RFC 3621) | Une communauté SNMP en écriture sur les commutateurs | Relance même sans contrôleur, mais donne à la plateforme le droit d'écrire sur un commutateur : une erreur d'index coupe un autre appareil. Contraire à l'esprit de l'ADR 0057. |

**Retenu : A + B + C, en trois lots. D est écarté** : c'est le seul moyen d'agir sur un
commutateur, et l'ADR 0057 a justement fermé cette porte. Si le CRI n'a pas de contrôleur
pilotable, la relance reste manuelle et la plateforme dit précisément quelle borne relancer.

## Conception

### 1. Capteurs Wi-Fi (lot 1)

Un capteur est un équipement de l'inventaire de type `WIFI_SENSOR` (nouveau), rattaché à un site et
à une **zone** (texte libre : « Bâtiment A, amphi 2 »). Il fait tourner l'agent existant, avec un
nouveau collecteur `wifi` (Linux d'abord, avec `iw` et `wpa_cli` ou NetworkManager ; Windows avec
`netsh wlan` plus tard).

Toutes les 5 minutes (réglable), le collecteur :

1. lit l'état de l'association en cours : SSID, BSSID de la borne, bande, canal, signal (dBm),
   débit négocié ;
2. si l'option `full_cycle` est active (1 cycle sur 3 par défaut), se déconnecte puis se reconnecte
   et chronomètre l'association et l'obtention d'une adresse DHCP ;
3. résout un nom (DNS) et chronomètre ;
4. fait une requête HTTP vers une cible configurée (l'ENT par défaut) et chronomètre ;
5. envoie 10 pings vers la passerelle : latence moyenne et pertes.

Mesures envoyées (préfixe `wifi.`) :

| Clé | Unité | Sens |
| --- | --- | --- |
| `wifi.signal` | dBm | force du signal de la borne associée |
| `wifi.link.rate` | Mbit/s | débit négocié |
| `wifi.assoc.time` | ms | temps d'association (cycle complet seulement) |
| `wifi.dhcp.time` | ms | temps d'obtention d'adresse (cycle complet seulement) |
| `wifi.dns.time` | ms | résolution DNS |
| `wifi.http.time` | ms | requête vers la cible |
| `wifi.gateway.latency` | ms | latence vers la passerelle |
| `wifi.gateway.loss` | % | pertes vers la passerelle |
| `wifi.ok` | 100 / 0 | toutes les étapes réussies |

Le BSSID de la borne associée accompagne le relevé comme **étiquette**, pas comme mesure : il
sert à rattacher la mesure à la borne de l'inventaire (correspondance par adresse MAC de la borne,
comme les voisins LLDP). Un échec dit **à quelle étape** il s'est produit (`wifi.fail.step` :
`ASSOC`, `DHCP`, `DNS`, `HTTP`) : « pas d'adresse DHCP » et « pas de signal » ne se corrigent pas de
la même façon.

Règles prêtes à l'emploi, créées **inactives** (comme les règles de sondes) : « Wi-Fi inaccessible
depuis la zone » (`wifi.ok` = 0 trois fois de suite), « Signal faible » (< −75 dBm sur 15 min),
« Connexion lente » (`wifi.dhcp.time` > 5 000 ms), « Pertes élevées » (> 5 % sur 15 min).

Le capteur ne mesure qu'avec **son** identité : il ne voit pas les autres clients, ne capture aucun
trafic. Les identifiants du réseau Wi-Fi restent dans la configuration du capteur, jamais dans la
plateforme.

### 2. Connecteur de contrôleur Wi-Fi (lot 2)

Même patron que l'ADR 0055 :

- un **port** `WifiControllerSource` dans `collection.port`, des adaptateurs remplaçables ; le
  premier est `UnifiControllerSource` (API du contrôleur UniFi Network). Le choix d'un second
  adaptateur (Omada, Aruba Instant On, Ruckus…) attend la réponse du CRI ;
- une configuration par contrôleur : site, adresse, référence de jeton `env:NOM` en lecture,
  certificat attendu (empreinte) ou CA, intervalle ;
- garde anti-SSRF sur l'adresse, délai borné, réponses limitées en taille.

Un passage (toutes les 2 minutes par défaut) lit chaque borne connue du contrôleur et :

- la rattache à l'équipement de l'inventaire (adresse MAC, sinon adresse IP) ; une borne inconnue
  est proposée à l'import, jamais créée en silence ;
- publie ses mesures : `ap.connected` (100/0, vu du contrôleur), `ap.clients`, `ap.channel.util`
  (% d'occupation par bande), `ap.uptime`, `ap.satisfaction` quand le contrôleur la fournit ;
- ne conserve **aucun** client individuel : seuls les comptes agrégés sont gardés.

Une borne que le contrôleur voit déconnectée ouvre une alerte `COLLECTION` sur la borne, comme un
agent muet. Le contrôleur lui-même injoignable ouvre une seule alerte sur le contrôleur, et les
bornes ne sont **pas** déclarées en panne pour autant (on ne sait pas).

### 3. Retour de courant et relance (lot 3)

**Reconnaître un retour de courant sur un site.** Un fait « retour de courant » est enregistré pour
un site quand au moins une de ces conditions est vraie :

- un onduleur du site repasse sur secteur (tension d'entrée qui revient au-dessus du seuil après
  être tombée) ;
- au moins 3 équipements du site redémarrent dans une fenêtre de 10 minutes (trap `coldStart` ou
  uptime qui retombe), réglable par site.

Le fait est daté, visible dans la chronologie du site, et un seul fait est créé par fenêtre.

**Vérifier le retour du Wi-Fi.** Un délai après le fait (10 minutes par défaut, réglable par site,
le temps que tout démarre), la plateforme passe en revue les bornes du site : vue du contrôleur
(connectée) et, à défaut de contrôleur, joignable en ICMP. Le résultat est un **bilan de reprise** :
X bornes revenues, Y restées muettes, avec leur nom et leur zone.

- Tout est revenu : le bilan est enregistré, **personne n'est réveillé**.
- Des bornes restent muettes : une alerte « Wi-Fi non revenu après coupure » s'ouvre sur le site,
  avec la liste. Si une relance est possible et permise, elle est tentée d'abord (ci-dessous) ;
  l'astreinte n'est prévenue que si la relance échoue ou n'est pas permise.

**Ordre de relance.** Si le contrôleur lui-même ne répond pas et qu'il tourne sur une VM connue de
l'hyperviseur, la plateforme propose d'abord de **relancer le contrôleur** par l'action d'hyperviseur
existante (ADR 0055/0057, toujours sous approbation). Les bornes ne sont relancées qu'une fois le
contrôleur revenu : relancer une borne sans contrôleur ne sert à rien.

**Relancer une borne.** C'est une nouvelle sorte d'action, **« redémarrer la borne par son
contrôleur »**, distincte des actions d'agent :

- elle passe par l'API du contrôleur, avec un **second jeton**, distinct du jeton de lecture, au seul
  droit de redémarrer un appareil (même principe que le jeton d'alimentation de l'ADR 0055) ;
- elle n'est permise que sur un équipement de type `WIFI_ACCESS_POINT` **rattaché à ce contrôleur** :
  jamais un commutateur, un routeur, ni le contrôleur lui-même. L'ADR 0057 est amendé dans ce sens
  par l'ADR 0062 : l'interdiction reste entière pour les actions d'agent et pour tout autre
  équipement réseau ;
- par défaut, **sous approbation** ; le CRI peut l'autoriser en **automatique seulement dans le cadre
  d'un bilan de reprise après coupure**, jamais sur une simple alerte ;
- elle hérite des garde-fous de l'ADR 0057 : vérification (la borne est-elle revenue dans les
  5 minutes ?), limite de fréquence (2 relances automatiques par borne et par 24 h par défaut),
  passage d'office en approbation après une relance inefficace, astreinte prévenue en cas d'échec ;
- pas plus de N bornes relancées en même temps sur un site (5 par défaut), pour ne pas couper tout
  un bâtiment d'un coup ;
- chaque relance est auditée (qui, quoi, pourquoi : bilan de reprise ou demande manuelle).

### 4. Écrans et page de statut

- **Écran « Wi-Fi »** (nouvel onglet, lecture pour tous les rôles du site, réglages pour
  l'administrateur) :
  - une ligne par zone : dernier état des capteurs (vert / orange / rouge), signal, temps de
    connexion, pertes ; un clic ouvre les courbes ;
  - une ligne par borne : connectée, clients, occupation du canal, uptime ;
  - les bilans de reprise après coupure, avec les relances faites et leur résultat.
- **Page de statut publique** : un composant « Wi-Fi » par site ou par zone, dont l'état vient des
  capteurs de la zone (au moins un capteur en échec → « perturbé » ; tous en échec → « en panne »),
  et non du seul ping des bornes.
- **Rapport Wi-Fi** (dans les rapports existants, mensuel) : pour chaque zone, part du temps où
  `wifi.ok` = 0, signal médian, heures de saturation (clients et occupation du canal par heure de la
  semaine), nombre de coupures et durée moyenne de reprise. C'est la pièce que le CRI montre pour
  obtenir des bornes.

## Découpage et ordre

1. **Lot 1, capteurs** : collecteur `wifi` de l'agent (Linux), type `WIFI_SENSOR`, zone, mesures,
   règles inactives, écran Wi-Fi (partie zones), composant de la page de statut. Utile seul, quelle
   que soit la marque.
2. **Lot 2, contrôleur** : port et adaptateur UniFi en lecture, rattachement des bornes, mesures,
   alerte de borne déconnectée, écran Wi-Fi (partie bornes), rapport.
3. **Lot 3, reprise après coupure** : fait « retour de courant », bilan de reprise, alerte, action
   « redémarrer la borne par son contrôleur » avec son jeton, amendement de l'ADR 0057.

Chaque lot se livre et se teste seul.

## Ce qu'il faut demander au CRI

- La marque et le modèle des bornes et du contrôleur (Q13), et la version du contrôleur.
- Si le contrôleur tourne sur une VM (et laquelle) ou sur un boîtier.
- Si les onduleurs sont équipés d'une carte réseau.
- Les zones où les plaintes sont les plus fortes, pour y poser les premiers capteurs (3 à 5 pour
  commencer).
- Un compte Wi-Fi dédié aux capteurs (pas le compte d'un élève).

## Laissé au constructeur

- Le choix exact des commandes Linux du collecteur (`iw`/`wpa_cli` ou `nmcli`), selon ce qui est le
  plus fiable sur Raspberry Pi OS.
- Le schéma des tables et les numéros de migration.
- La présentation précise de l'écran, dans le style des écrans existants.
- Les seuils par défaut ci-dessus peuvent être ajustés pendant les tests, en le notant dans l'ADR.

## Choix faits sans le CRI (à valider)

- Coupure PoE écartée (approche D).
- Relance automatique de borne limitée au bilan de reprise après coupure ; partout ailleurs, sous
  approbation.
- UniFi comme premier adaptateur, parce que le modèle UniFi existe déjà dans le projet.
- Capteurs sous Linux (Raspberry Pi) d'abord : un poste Windows se met en veille et bouge.
