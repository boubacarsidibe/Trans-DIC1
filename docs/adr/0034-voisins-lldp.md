# ADR 0034 : voisins LLDP et topologie proposée

- Statut : accepté
- Date : 2026-11-12
- Lot 4 (section 2.1 de `docs/analyse-ecarts-concurrents-et-ml.md`)

## Contexte

La topologie de la plateforme est entièrement saisie à la main : un administrateur déclare que tel
équipement dépend de tel autre. Elle sert à l'impact d'une panne, au regroupement des alertes de
collecte (ADR 0014) et au diagnostic (ADR 0024) — c'est-à-dire que tout ce qui en dépend ne vaut
que ce que vaut la saisie. Dans un parc qui bouge, elle vieillit en silence.

Les commutateurs, eux, savent déjà qui est branché où : LLDP est fait pour cela, tous les
équipements d'infrastructure le parlent, et LibreNMS, SolarWinds et PRTG s'en servent pour dessiner
la carte tout seuls.

## Décision

Lire les voisins LLDP par SNMP, et **proposer** les liens correspondants.

### Ce qui est lu

Cinq colonnes de `lldpRemTable` (identité du châssis, port, description du port, nom et
description du système), la table des adresses de gestion annoncées, et le nom des ports locaux
pour dire « sur Gi0/1 » plutôt que « sur le port 3 ».

Une fois par heure, pas plus : un voisinage ne change pas toutes les minutes. Un équipement qui ne
parle pas LLDP rend une table vide au premier parcours, ce qui ne coûte presque rien.

L'index d'une ligne LLDP commence par un **repère de temps** qui change à chaque réapparition du
voisin. Il n'entre pas dans l'identité d'un voisin : sans cette précaution, un câble rebranché
créerait un voisin de plus à chaque lecture.

### Ce qui est reconnu

Un voisin s'annonce lui-même. Pour le rapprocher de l'inventaire :

1. par l'**adresse de gestion** qu'il annonce, qui ne trompe pas ;
2. à défaut par son **nom**, domaine et casse mis à part, qui peut se répéter dans un parc mal
   tenu.

Un voisin qu'on ne reconnaît pas reste affiché, sans rattachement : c'est souvent un équipement à
inventorier, et c'est une information en soi.

### Ce que la plateforme ne fait pas

**Elle ne touche pas à la topologie.** Les voisins sont enregistrés et montrés sur l'écran
Topologie ; un administrateur accepte ou écarte chaque proposition. Deux raisons :

- un équipement s'annonce lui-même en LLDP, et rien ne garantit qu'il dise vrai ;
- **LLDP dit que deux machines sont voisines, pas laquelle dépend de l'autre.** Le sens est
  proposé d'après le type — un poste dépend d'un commutateur, un commutateur d'un routeur — et
  l'administrateur le retourne d'un clic. Deviner ce sens en silence produirait une carte d'impact
  fausse, et tout ce qui s'appuie dessus avec elle.

Écarter une proposition la fait taire sans effacer le voisin : l'information reste, c'est la
suggestion qui disparaît. Un voisin qui n'est plus vu — câble débranché — disparaît de lui-même au
passage suivant.

## Alternatives écartées

- **Créer les liens automatiquement** : c'est ce que font plusieurs outils comparables, et c'est
  tentant. Mais la topologie de cette plateforme n'est pas un dessin : elle décide de l'impact
  d'une panne et du regroupement des alertes. Un lien inventé dans le mauvais sens fausserait
  silencieusement le diagnostic.
- **CDP (Cisco) en plus de LLDP** : son MIB est propriétaire et son OID dépend du constructeur.
  LLDP est la norme, et tout matériel récent le parle, Cisco compris. À reprendre si le parc de
  l'école comporte du matériel qui ne fait que du CDP.
- **Déduire les liens des tables ARP et MAC** : possible, mais on y voit les machines
  *terminales* plutôt que la structure, et le bruit est considérable.
- **Un écran de carte dessinée automatiquement** : l'écran Topologie existe déjà ; lui ajouter un
  panneau de propositions coûte peu et ne change pas les habitudes.

## Conséquences

- **La topologie reste une décision humaine.** La plateforme fait gagner la saisie, pas le
  jugement.
- Rien n'est vu si l'équipement n'est pas supervisé en SNMP, s'il ne parle pas LLDP, ou si LLDP
  n'est pas activé dessus — ce qui est souvent le cas par défaut sur les commutateurs d'entrée de
  gamme.
- Le rapprochement par nom peut se tromper si deux équipements portent le même nom court dans
  l'inventaire : le premier trouvé gagne. L'écran dit toujours comment le voisin a été reconnu,
  pour qu'on puisse en juger.
- Cinq parcours de table par équipement et par heure : négligeable pour un parc d'école, à
  surveiller sur un parc de plusieurs centaines d'équipements.
- **Rien n'a été éprouvé sur du vrai matériel.** Les tables d'épreuve des tests sont construites à
  la main d'après LLDP-MIB ; aucun commutateur de l'EPT n'a encore été lu.

## Mise à jour du 2026-12-02

Une relecture a relevé six limites. Cinq sont levées ou réduites, la sixième ne peut l'être que
sur le terrain. La décision ne change pas : **la plateforme propose, l'administrateur décide**, et
rien n'est ajouté à la topologie sans lui.

- **CDP en repli.** L'alternative écartée plus haut est reprise, mais seulement en repli : un
  équipement dont la table LLDP est vide est relu dans le cache CDP (CISCO-CDP-MIB : nom de
  l'appareil, port, plateforme, adresse ; nom des interfaces locales par IF-MIB). Sur un équipement
  qui parle les deux, le même voisin viendrait deux fois. Le voisin garde le protocole qui l'a
  rapporté (migration V67), et l'écran le dit.
- **IPv6.** Les adresses de gestion IPv6 sont lues (type 2, seize octets) et comparées sous une
  seule écriture des deux côtés : `2001:DB8::5` saisi dans l'inventaire reconnaît
  `2001:db8:0:0:0:0:0:5` annoncé en LLDP. Aucune résolution DNS.
- **Homonymes.** « Le premier trouvé gagne » est abandonné. Un nom court porté par plusieurs
  équipements ne reconnaît plus personne : le voisin reste non rattaché, avec le motif `NOM_AMBIGU`
  affiché, et l'administrateur relie à la main. L'adresse de gestion, unique en base, n'a pas ce
  problème.
- **Sens proposé.** Il tient compte de la topologie avant le type. Le sens qu'une boucle ferait
  refuser n'est jamais proposé (`BOUCLE`). Entre deux équipements de même type, celui qui a déjà un
  amont est relié vers le cœur, l'autre en dépend (`TOPOLOGIE`). Sinon le type décide (`TYPE`), et
  quand rien ne les distingue l'écran le dit (`INDETERMINE`) au lieu de deviner. Le motif est
  affiché sous les boutons. LLDP ne dit toujours pas qui dépend de qui : l'administrateur confirme.
- **Une topologie qui vieillit ne se tait plus.** Chaque lien du graphe porte l'avis du voisinage
  récent, c'est-à-dire des lectures de moins de trois intervalles : `CONFIRME` si l'un des deux voit
  l'autre au bout d'un port, `NON_REVU` si les deux parlent LLDP et qu'aucun ne voit l'autre,
  `INCONNU` sinon. L'écran signale les liens `NON_REVU`. Ce n'est pas la preuve d'une erreur — un
  lien de dépendance peut passer par un commutateur non supervisé, ou être logique comme celui
  d'une VM à son hôte — mais un câble déplacé sans que la topologie suive se voit désormais, au lieu
  de fausser l'impact et le regroupement en silence. Le statut n'entre pas dans les calculs : un
  doute ne doit pas retirer un lien qu'un administrateur a déclaré.
- **Toujours rien d'éprouvé sur du vrai matériel**, ni LLDP ni CDP. Les tables d'épreuve sont
  construites d'après les MIB. Le premier commutateur de l'EPT lu dira si les colonnes et les index
  sont rendus comme prévu ; l'adresse CDP surtout, rendue en octets bruts, dépend de la façon dont
  l'agent SNMP l'écrit (hexadécimal, ou texte quand les quatre octets sont imprimables, les deux
  étant lus).

**Une fois par heure, pour tous.** La date de la dernière lecture se déduisait des voisins : un
équipement sans voisin n'en avait aucune et était relu à chaque passage de la tâche, toutes les
cinq minutes ; un équipement injoignable aussi, et chaque tentative attendait l'expiration des
délais SNMP. Chaque tentative est désormais datée en base (table `lldp_read`, migration V68), avec
son résultat : `LLDP`, `CDP`, `AUCUN` (réponse sans voisin) ou `ECHEC` (pas de réponse). Un
équipement n'est relu qu'une fois par intervalle, quel que soit ce résultat. En base et non en
mémoire : deux instances peuvent se relayer sur la même base (verrou des tâches `JobGuard`, essai à
deux instances du 27 novembre), et une mémoire propre à chacune ferait relire en double. Contrepartie : un équipement injoignable au moment de sa lecture attend
l'heure suivante pour ses voisins ; sa supervision, elle, n'est pas concernée.
