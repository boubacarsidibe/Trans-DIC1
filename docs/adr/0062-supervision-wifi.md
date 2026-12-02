# ADR-0062 — Supervision du Wi-Fi : capteurs de qualité ressentie, connecteur de contrôleur et relance des bornes après une coupure de courant

- Statut : proposé
- Date : 2026-12-02
- Évolution demandée par le CRI (plaintes des élèves sur le Wi-Fi, Wi-Fi qui ne revient pas après une
  coupure de courant)
- Précise l'[ADR 0057](0057-correction-a-distance-enrichie.md) (interdiction d'agir sur un équipement
  réseau) ; reprend le patron de l'[ADR 0055](0055-connecteur-hyperviseur.md) ; s'appuie sur
  l'[ADR 0019](0019-sondes-actives.md), l'[ADR 0026](0026-page-de-statut.md) et
  l'[ADR 0018](0018-perimetre-par-site.md)
- Conception détaillée : [`2026-12-02-supervision-wifi-design.md`](../superpowers/specs/2026-12-02-supervision-wifi-design.md)

## Contexte

Les élèves se plaignent du Wi-Fi, mais personne ne peut dire où, quand ni pourquoi : la plateforme ne
voit des bornes que « répond au ping » et un nombre de clients (modèle UniFi, OID non vérifiés).
Après une coupure de courant, des bornes restent bloquées jusqu'au passage d'un technicien, en
général parce qu'elles ont démarré avant le contrôleur, le commutateur PoE ou le DHCP.

L'ADR 0057 interdit toute action corrective sur un routeur, un commutateur ou une borne Wi-Fi. La
marque des bornes et du contrôleur n'est pas encore confirmée par le CRI.

## Options

Pour mesurer la qualité : (a) SNMP seul sur les bornes — dit si la borne vit, pas ce que vit
l'élève ; (b) **capteurs** : l'agent existant, sur un petit boîtier Linux posé dans une salle, se
connecte réellement au Wi-Fi et chronomètre chaque étape.

Pour l'état des bornes : (a) SNMP seul ; (b) **connecteur de contrôleur** par adaptateurs, sur le
patron du connecteur d'hyperviseur.

Pour relancer une borne : (a) **couper et rallumer le port PoE** du commutateur par SNMP SET
(POWER-ETHERNET-MIB) — marche sans contrôleur, mais donne le droit d'écrire sur un commutateur, où une
erreur d'index coupe un autre appareil ; (b) **redémarrer la borne par l'API de son contrôleur**, avec
un jeton distinct limité au redémarrage.

## Décision

Capteurs (b), connecteur de contrôleur (b), relance par le contrôleur (b). La coupure PoE est
écartée.

- **Capteurs** : type d'équipement `WIFI_SENSOR`, rattaché à un site et à une zone ; collecteur
  `wifi` de l'agent (Linux d'abord). Mesures `wifi.signal`, `wifi.link.rate`, `wifi.assoc.time`,
  `wifi.dhcp.time`, `wifi.dns.time`, `wifi.http.time`, `wifi.gateway.latency`, `wifi.gateway.loss`,
  `wifi.ok`, et l'étape en échec. Règles prêtes à l'emploi créées inactives.
- **Contrôleur** : port `WifiControllerSource`, premier adaptateur UniFi ; jeton de lecture en
  `env:…`, garde anti-SSRF, certificat attendu. Mesures par borne (`ap.connected`, `ap.clients`,
  `ap.channel.util`, `ap.uptime`). Aucun client individuel n'est conservé (ni MAC, ni nom).
- **Retour de courant** : fait enregistré par site quand un onduleur repasse sur secteur ou quand au
  moins 3 équipements du site redémarrent en 10 minutes. Après un délai (10 minutes par défaut), un
  **bilan de reprise** liste les bornes revenues et muettes. Tout revenu : personne n'est prévenu.
- **Relance** : action « redémarrer la borne par son contrôleur », par un **second jeton** limité au
  redémarrage. Permise seulement sur une borne (`WIFI_ACCESS_POINT`) rattachée à ce contrôleur.
  Sous approbation par défaut ; automatique seulement si le CRI l'active, et seulement dans un bilan
  de reprise. Hérite de la vérification, de la limite de fréquence et de l'appel à l'astreinte de
  l'ADR 0057 ; 5 bornes au plus relancées en même temps par site. Si le contrôleur ne répond pas et
  tourne sur une VM connue, la relance de la VM (ADR 0055) est proposée d'abord.
- **Amendement de l'ADR 0057** : l'interdiction d'agir sur un équipement réseau reste entière pour
  les actions d'agent et pour tout routeur, commutateur ou contrôleur. La seule exception est la
  relance d'une borne par son contrôleur, dans le cadre ci-dessus.
- **Page de statut** : l'état public du Wi-Fi d'une zone vient de ses capteurs, pas du ping des
  bornes.

## Conséquences

- Le CRI dispose d'une preuve chiffrée par zone et par heure (rapport mensuel) pour confirmer les
  plaintes et justifier l'achat de bornes.
- Une coupure de courant ne demande plus de déplacement tant que le contrôleur répond et que la
  relance est permise.
- Il faut acheter et poser des capteurs (3 à 5 pour commencer) et créer un compte Wi-Fi dédié.
- Un second jeton du contrôleur est à créer et à garder ; il ne peut que redémarrer un appareil.
- À établir par les tests : collecteur contre des sorties de commandes enregistrées, adaptateur
  UniFi contre des réponses JSON enregistrées et un faux serveur HTTP, détection du retour de courant,
  bilan, refus de relancer autre chose qu'une borne, limite de fréquence et de simultanéité.

## Limites

- Sans contrôleur pilotable, la relance reste manuelle : la plateforme dit seulement quelle borne
  relancer.
- Le seul adaptateur prévu est UniFi ; les autres marques attendent la réponse du CRI (Q13).
- Pas de carte de couverture, pas de réglage radio, pas de formulaire de plainte.
- Aucun essai sur matériel réel possible sur le poste de développement.
