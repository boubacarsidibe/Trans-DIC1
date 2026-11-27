# Cours : les méthodes statistiques et d'apprentissage

Un seuil fixe (« processeur au-dessus de 90 % ») ne suffit pas à superviser : il ne voit ni un
serveur qui tourne à 40 % au lieu de ses 5 % habituels à 3 h du matin, ni un disque qui se remplira
dans six jours, ni un balayage de ports. La plateforme emploie donc une douzaine de méthodes
statistiques. Ce chapitre les explique une à une : **le principe**, **la formule**, **pourquoi
celle-là**, et **comment Trans-DIC1 l'applique**. Un principe les tient toutes :

> **Pas de boîte noire.** Chaque méthode doit pouvoir s'expliquer en une phrase à l'opérateur qui
> reçoit l'alerte, avec les chiffres qui l'ont déclenchée. Aucune ne s'applique seule sans
> qu'une personne puisse la contester ; les modèles appris proposent, l'humain décide.

## Les statistiques robustes : médiane et écart absolu médian

**Le problème.** La moyenne et l'écart-type sont **fragiles** : une seule valeur aberrante les tire.
Si la normale d'un serveur est calculée sur quatre semaines dont une contient une panne à 100 %,
la moyenne monte, l'écart-type explose, et la panne suivante paraît « normale ». C'est un piège
mortel pour un détecteur d'anomalies : **les incidents passés apprennent au détecteur à les
ignorer**.

**La parade** : la **médiane** (la valeur du milieu une fois les valeurs triées) et l'**écart absolu
médian** (MAD, *median absolute deviation*) :

    MAD = médiane( |xᵢ − médiane(x)| )

La moitié des données peut être aberrante sans que ces deux nombres bougent beaucoup (on dit que
leur **point de rupture** est de 50 %, contre 0 % pour la moyenne). Pour une loi normale,
`1,4826 × MAD` estime l'écart-type ; on peut donc s'en servir comme d'un écart-type robuste.

**Dans Trans-DIC1**, c'est la brique de base de presque tout : la normale d'anomalie commence par
écarter, à l'aide de la médiane et du MAD, les heures trop éloignées (les anciens incidents), puis
calcule moyenne et écart-type sur le reste ; la comparaison aux semblables, la rupture de niveau, le
seuil adaptatif s'en servent aussi.

## Le score d'écart : le z-score par créneau

**Le principe.** Combien d'écarts-types une valeur est-elle loin de sa normale ?

    z = (x − μ) / max(σ, plancher)

**L'astuce métier : le créneau.** Un serveur n'a pas la même vie à 14 h un mardi et à 3 h un
dimanche. La normale est donc calculée **par créneau** : la même heure (heure de Dakar), le même type
de jour (ouvré ou week-end), sur les 28 derniers jours. Au moins 6 valeurs sont exigées ; sinon on
se rabat sur la même heure tous jours confondus (au moins 3 valeurs) ; sinon on ne juge pas.

**Le plancher d'écart-type** (1 % de la moyenne, au moins 0,5) : une série parfaitement plate a un
écart-type nul, et la moindre variation donnerait un score infini.

**L'hystérésis.** L'alerte s'ouvre à z ≥ 3,5 (réglable de 1,5 à 10) et ne se referme que sous 70 %
de ce seuil. Sans cet écart entre ouverture et fermeture, une valeur qui oscille autour du seuil
ouvrirait et fermerait une alerte à chaque mesure (le « clignotement »).

**Dans Trans-DIC1** (ADR 0015, `AnomalyDetectionService`) : toutes les 10 minutes, la moyenne des
15 dernières minutes est comparée à la normale de son créneau, calculée par la base sur les résumés
horaires. Le message dit tout : « cpu.usage = 95,0 % alors que la normale en semaine vers 14 h est
30,1 ± 1,4 (écart de 46,4 écarts-types) ». Le **seuil adaptatif** d'une règle (ADR 0049) applique la
même normale robuste pour fixer un seuil propre à chaque équipement et chaque heure.

## La bande de tolérance par lissage exponentiel

**Le besoin.** La normale par créneau demande des semaines d'historique par indicateur. Pour des
milliers de ports réseau, il faut une méthode **sans historique** et **à mémoire courte**.

**La moyenne mobile exponentielle** (EWMA) met à jour une moyenne à chaque mesure :

    niveau ← niveau + α × (x − niveau)          avec α = 0,05

Chaque mesure compte pour 5 %, la précédente pour 5 % × 95 %, et ainsi de suite : le poids décroît
exponentiellement, soit une mémoire d'environ 1/α = 20 à 40 mesures. On tient de même une moyenne
exponentielle de l'**écart absolu** au niveau. La bande vaut `niveau ± 6 × écart`. L'état tient en
**quatre nombres** par indicateur : niveau, écart, nombre de mesures, série en cours.

**Le piège, et sa correction.** Une bande naïve **s'auto-détruit** : la valeur aberrante entre dans
la moyenne, gonfle l'écart, et la bande s'élargit assez pour accepter la suivante. Les mesures sont
donc **winsorisées** (ramenées à une borne) avant d'entrer dans le lissage — à **deux écarts** du
niveau, et non au bord de la bande : un essai mesuré a montré que ramener au bord (6 écarts)
apprenait encore un écart sept fois trop grand à chaque pointe. **Dans Trans-DIC1** (ADR 0043,
`ExponentialBand`, table `metric_band`) : utilisable après une vingtaine de mesures, c'est-à-dire
quelques minutes, sur chaque indicateur et chaque port.

## La rupture de niveau : le CUSUM

**Le besoin.** Un serveur dont la latence passe de 20 à 26 ms et **y reste** : aucun seuil ne le voit,
aucune valeur n'est aberrante, et pourtant quelque chose a changé (une mise à jour, un disque qui
fatigue).

**Le CUSUM** (*cumulative sum*, Page, 1954), méthode de la **maîtrise statistique des procédés**
industriels, regarde la **somme cumulée des écarts** à la normale plutôt que les valeurs. Avec
l'écart réduit `zₜ = (xₜ − μ) / σ` :

    S⁺ₜ = max(0, S⁺ₜ₋₁ + zₜ − k)        (hausse)
    S⁻ₜ = max(0, S⁻ₜ₋₁ − zₜ − k)        (baisse)
    alerte si S⁺ ou S⁻ dépasse h

Du bruit se compense et la somme reste près de zéro ; un décalage, même petit, pousse toujours dans
le même sens et la somme s'éloigne. Le terme `k` (*drift*) ramène la somme vers zéro à chaque pas pour
qu'elle ne dérive pas sur du bruit. Les valeurs classiques **k = 0,5 et h = 5** détectent un décalage
d'un écart-type en une dizaine de pas. Bonus : en remontant au dernier instant où la somme valait
zéro, on **date le début** du changement.

**Dans Trans-DIC1** (ADR 0038, `LevelShift`) : chaque heure, sur 14 jours de moyennes horaires de
chaque indicateur. Le régime de référence est estimé sur le **premier tiers** de la série, par
médiane et MAD — une moyenne serait tirée par la rupture qu'on cherche. L'avertissement s'ouvre si le
niveau a changé **et y est resté**.

## La prévision : moindres carrés et Holt-Winters

### La droite des moindres carrés

**Le besoin.** « Quand le disque sera-t-il plein ? » On ajuste une droite `y = a + b·t` sur les
moyennes horaires des 14 derniers jours, en minimisant la somme des carrés des écarts. Les formules
fermées :

    b = Sxy / Sxx = Σ(tᵢ − t̄)(yᵢ − ȳ) / Σ(tᵢ − t̄)²        a = ȳ − b·t̄
    r² = 1 − Σ(yᵢ − ŷᵢ)² / Σ(yᵢ − ȳ)²

La pente `b` dit de combien de points l'occupation monte par jour ; les jours restants valent
`(limite − valeur actuelle) / b`. Le **r²** (part de la variation expliquée par la droite) donne la
confiance : haute au-dessus de 0,8, moyenne au-dessus de 0,5, faible en dessous. **Détail qui
compte** : la valeur actuelle retenue est la plus basse entre ce que dit la droite et la dernière
mesure ; après un nettoyage (disque revenu de 75 % à 30 %), la droite encore tirée par les jours de
hausse ne dira pas « plein dans trois jours ».

### Le lissage exponentiel triple : Holt-Winters

Une droite ignore les **cycles** : une occupation mémoire qui monte chaque après-midi et redescend
la nuit touche sa limite **au pic**, pas en moyenne. **Holt-Winters additif** lisse trois
composantes séparément, avec une saison de période 24 heures :

    niveau   ℓₜ = α (yₜ − sₜ₋₂₄) + (1 − α)(ℓₜ₋₁ + bₜ₋₁)
    tendance bₜ = β (ℓₜ − ℓₜ₋₁)   + (1 − β) bₜ₋₁
    saison   sₜ = γ (yₜ − ℓₜ)     + (1 − γ) sₜ₋₂₄
    prévision à h heures : ŷₜ₊ₕ = ℓₜ + h·bₜ + sₜ₊ₕ₋₂₄

Coefficients fixes (α = 0,3, β = 0,05, γ = 0,2) et non optimisés : sur quatorze jours horaires,
l'optimisation coûte une recherche à chaque calcul pour un gain illusoire. Il faut **deux cycles
complets** (48 heures) pour distinguer une saison d'un accident.

**Choisir entre les deux.** Aucune méthode n'est la meilleure dans l'absolu. La plateforme fait une
**épreuve** : elle cache les dernières heures, prévoit avec chaque modèle, compare l'erreur, et
retient le gagnant (ADR 0036, `SeasonalForecast`, `ForecastModels`). Le message gagne en précision :
« saturé dans trois jours, **vers 14 h** ».

## L'anomalie sur plusieurs mesures : forêt d'isolement et Mahalanobis

**Le besoin.** Un serveur à 35 % de processeur qui répond en 23 ms : chaque valeur, prise seule, est
banale. C'est leur **combinaison** qui est anormale — d'ordinaire, à 35 % de charge, ce serveur répond
en 8 ms.

### La forêt d'isolement

**Le principe** (Liu, Ting et Zhou, 2008) : un point rare est facile à isoler. On découpe l'espace au
hasard, encore et encore ; un point ordinaire, noyé parmi ses semblables, demande beaucoup de
découpes avant d'être seul, un point rare très peu. La **profondeur moyenne** d'isolement sur 100
arbres aléatoires donne un score entre 0 et 1 (proche de 1 = anomalie).

**La limite mesurée** : la version d'origine découpe perpendiculairement aux axes, et ne voit pas un
point qui reste dans l'étendue de chaque colonne prise à part. Sur notre jeu d'épreuve, le serveur
« 35 %, 23 ms » obtenait 0,568, sous le 95ᵉ centile des heures ordinaires : invisible. Les découpes
selon une **direction aléatoire** (forêt d'isolement étendue) portent le score à 0,607 — mieux, mais
toujours insuffisant. D'où la seconde méthode.

### La distance de Mahalanobis

Elle mesure l'éloignement d'un point au centre des données **en tenant compte des corrélations** :

    D²(x) = (x − μ)ᵀ Σ⁻¹ (x − μ)

où Σ est la matrice de covariance. Si processeur et latence montent d'habitude ensemble, Σ le sait,
et un point où la latence monte **sans** le processeur est loin, même si chaque coordonnée est
ordinaire. Sous hypothèse normale, D² suit une loi du χ² à *p* degrés de liberté, ce qui donne un
seuil de décision.

**Dans Trans-DIC1** (ADR 0037, `IsolationForest`, `MultivariateAnomalyService`) : chaque heure, les
deux méthodes jugent l'état d'ensemble de chaque équipement sur ses quatorze derniers jours ; l'une
voit les points isolés, l'autre les liens rompus. Une forêt d'isolement ne nomme pas de cause : elle
dit « cet état est rare », pas pourquoi. Le message cite donc les indicateurs les plus éloignés de
leur habitude, **comme une piste, jamais comme une explication**.

## Les liens entre mesures : la corrélation de rang de Spearman

**Le besoin.** Devant une alerte, on veut savoir quelles autres mesures ont bougé **avec** elle, sur
l'équipement et ses voisins : c'est souvent la piste de la cause.

**Spearman** corrèle les **rangs** plutôt que les valeurs : on remplace chaque valeur par son rang
dans la série, puis on calcule la corrélation de Pearson des rangs. Avec *n* points et dᵢ l'écart de
rang : `ρ = 1 − 6 Σdᵢ² / (n (n² − 1))`. Il capte toute relation **monotone** (pas seulement linéaire)
et résiste aux valeurs aberrantes.

**La leçon apprise à nos dépens** (ADR 0040) : la première version corrélait les **niveaux**. Sur
l'instance de démonstration, dont les indicateurs sont générés **indépendamment**, elle déclarait
cinq à sept séries sur quatorze « liées », avec des corrélations jusqu'à 0,95. Toutes fausses. C'est
la **corrélation fallacieuse** décrite par Yule en 1926 : deux marches aléatoires indépendantes
dérivent chacune de leur côté et se ressemblent longuement par hasard. La correction : corréler les
**variations** (différences d'une mesure à la suivante), qui, elles, sont à peu près indépendantes
dans le temps. Les faux liens ont disparu.

## Les balayages : l'entropie de Shannon

**Le besoin.** Distinguer un scanner, qui touche 500 machines dans la minute, d'un serveur de
sauvegarde qui en touche 50. Compter ne suffit pas : un annuaire parle à 200 machines.

**L'entropie** mesure l'**uniformité** d'une répartition. Si la source envoie la proportion pᵢ de ses
flux à la destination *i* :

    H = − Σ pᵢ log₂ pᵢ        normalisée : H / log₂(n) ∈ [0 ; 1]

Elle vaut 0 quand tout va au même endroit et 1 quand la répartition est parfaitement plate. Le
serveur de sauvegarde envoie presque tout vers deux ou trois machines (entropie basse) ; le scanner
touche chaque cible exactement une fois (entropie proche de 1). **Dans Trans-DIC1** (ADR 0033,
`FlowEntropy`, `ScanDetector`), chaque reconnaissance exige **deux conditions** : un compte (≥ 200
destinations pour une source) et une entropie (≥ 0,9), plus un troisième garde-fou pour le balayage
d'adresses (moins de 1 000 octets par flux : on sonde, on ne transfère pas).

## La comparaison aux semblables

**Le principe.** Un commutateur dont l'occupation processeur est à 60 % alors que les quatre autres
commutateurs du même modèle, sur le même site, sont autour de 10 % : il se démarque. On calcule la
**médiane** et le **MAD** du groupe, et l'écart robuste de chaque membre. **Dans Trans-DIC1** (ADR
0041, `PeerComparisonService`) : groupes par modèle s'ils comptent au moins quatre membres, sinon par
type ; aucun équipement jugé deux fois ; le message dit à quoi l'équipement a été comparé.

## Les seuils proposés : les centiles

Pour aider à écrire une règle, la plateforme propose trois seuils : les **99ᵉ, 95ᵉ et 90ᵉ centiles**
de ce que les équipements ont vraiment mesuré. Le 95ᵉ centile répond exactement à la question « au-
dessus de quoi suis-je dans les 5 % du temps les plus chargés ? ». Une moyenne plus k écarts-types
supposerait une loi en cloche, qu'un indicateur de supervision ne suit presque jamais. Chaque
proposition est **rejouée** sur l'historique (« ce seuil aurait ouvert 3 alertes ce mois-ci »), et
arrondie comme un humain l'aurait écrite (ADR 0035, `ThresholdAdvisor`).

## Les corrélations apprises : les règles d'association

**La méthode des paniers de supermarché** (Agrawal, 1993), appliquée au temps. Un « panier » est une
fenêtre fixe de dix minutes ; les « articles » sont les équipements qui y ont eu une alerte. Pour une
paire (A, B) :

    support(A, B)    = part des fenêtres où A et B apparaissent ensemble
    confiance(A → B) = support(A, B) / support(A)

On garde la confiance dans **la direction la plus forte** : une panne d'onduleur entraîne toujours la
baie (confiance 1), la baie tombe parfois seule (0,25) ; la moyenne aurait caché le lien. **Dans
Trans-DIC1** (ADR 0042, `AssociationRules`) : les paires trouvées sont **proposées** à
l'administrateur, qui les accepte ou les refuse ; acceptées, elles servent au regroupement en
incidents. Rien n'est appliqué sans accord humain.

## La similarité de messages

Deux alertes « Disque /var plein sur srv-web-01 » et « Disque /var plein sur srv-web-02 » sont de la
même nature. On compare leurs **gabarits** (le message dont on a retiré les nombres, adresses et noms
propres) par le **coefficient de Jaccard** sur les ensembles de mots : `J(A, B) = |A ∩ B| / |A ∪ B|`.
**Dans Trans-DIC1** (`MessageSimilarity`) : un critère du regroupement en incidents (ADR 0039).

## Apprendre de l'opérateur : le taux de réussite lissé

**Le besoin.** Le diagnostic classe les causes probables d'une alerte avec des poids initiaux
(« un équipement amont en panne » pèse 1,0). L'opérateur confirme ou refuse ; on veut que les poids
s'ajustent. Avec une seule variable explicative (la source de la cause), une régression logistique
revient **exactement** au taux de réussite par source. On écrit donc le taux, lissé vers le poids
initial pour qu'un petit nombre d'avis ne renverse pas tout :

    poids = (succès + k × poids_initial) / (propositions + k)        avec k = 20

C'est un **estimateur bayésien** (un *a priori* qui vaut k observations fictives). Avec peu d'avis,
le poids initial domine ; avec beaucoup, l'expérience. Et le chiffre se lit : « sur les 23 fois où
un amont en panne a été proposé, l'opérateur l'a retenu 19 fois » (ADR 0045, `CauseWeightLearning`).
**Ce sont les refus qui portent l'information** : chaque confirmation enregistre toutes les causes
proposées, retenues ou non.

## La prédiction de panne : la régression logistique

**Le besoin.** « Quels équipements risquent de tomber demain ? » On apprend sur une ligne par
équipement et par jour des 60 derniers jours, avec des variables (anomalies, avertissements,
prévision de saturation en cours, alerte instable, pics de processeur, mémoire et disque, pertes de
collecte, indicateurs muets) et une cible : une panne **le lendemain**.

**Le modèle** : la probabilité de panne vaut `p = 1 / (1 + e^−(w₀ + Σ wᵢ xᵢ))`. Les poids sont appris
par **descente de gradient** sur la log-vraisemblance, avec une **pénalité L2** (qui empêche un poids
de grandir sans limite sur un petit jeu de données). Écrite à la main, déterministe.

**L'évaluation honnête** : on apprend sur tout sauf les 7 derniers jours, et on évalue sur ces 7 jours.
**Jamais de découpage au hasard**, qui ferait prédire le passé avec le futur et donnerait des scores
flatteurs et faux. Deux mesures sont affichées telles quelles, même mauvaises : l'**AUC** (probabilité
qu'une machine tombée ait un score plus haut qu'une machine saine ; 0,5 = hasard, 1 = parfait) et le
**score de Brier** (erreur quadratique moyenne des probabilités ; plus bas = mieux). **L'explication**
: pour chaque équipement, les trois faits qui poussent le plus le score (poids × valeur), en clair
(« Disque jusqu'à 97 % en 24 h »). (ADR 0052, `LogisticModel`, `RiskService`.)

## Les requêtes web suspectes : la régression logistique sur trigrammes

Pour reconnaître une attaque dans une URL, la plateforme combine des **signatures** (motifs connus,
à la manière de l'OWASP CRS) et un **classifieur appris**. Les caractéristiques sont les **suites de
trois caractères** de la requête décodée (`')--`, `${j`, `../`, `%00` n'apparaissent pas dans une URL
ordinaire), rangées par **hachage** FNV-1a dans 2 048 cases (*feature hashing* : pas de dictionnaire
à transporter). Une régression logistique est entraînée sur un corpus versionné dans le dépôt : 973
requêtes d'attaque tirées de listes publiques sous licence MIT (SecLists, PayloadsAllTheThings) et des
requêtes légitimes. La somme des poids est divisée par la racine du nombre de suites distinctes, pour
qu'une URL longue ne devienne pas suspecte du seul fait de sa longueur (ADR 0029, `UrlModel`).

## Le budget d'erreur

Pour un service qui s'engage sur 99,5 % de disponibilité sur 30 jours, le **budget d'erreur** est de
0,5 %, soit 216 minutes. Deux chiffres : **ce qui est dépensé** (un constat : 119 % veut dire que le
mois est perdu) et **la vitesse de dépense** sur la dernière heure, rapportée à celle qui ferait durer
le budget exactement un mois. À **14,4**, le budget est épuisé en deux jours (30 jours / 14,4 ≈ 2
jours) : c'est le seuil d'alerte rapide recommandé par la pratique SRE de Google, repris tel quel
(ADR 0044, `ErrorBudget`).

## Récapitulatif

| Méthode | Question | Où |
| --- | --- | --- |
| médiane, MAD | quelle est la normale, malgré les incidents passés ? | partout |
| z-score par créneau | cette valeur est-elle anormale pour cette heure ? | `AnomalyDetectionService` |
| bande EWMA | ce port s'écarte-t-il de son habitude récente ? | `ExponentialBand` |
| CUSUM | le niveau a-t-il changé durablement ? | `LevelShift` |
| moindres carrés, Holt-Winters | quand la limite sera-t-elle atteinte ? | `CapacityForecast`, `SeasonalForecast` |
| forêt d'isolement, Mahalanobis | la combinaison des mesures est-elle anormale ? | `MultivariateAnomalyService` |
| Spearman sur variations | quelles mesures ont bougé avec l'alerte ? | `diagnostic` |
| entropie de Shannon | cette source balaie-t-elle le réseau ? | `ScanDetector` |
| médiane du groupe | cet équipement se démarque-t-il de ses semblables ? | `PeerComparisonService` |
| centiles | quel seuil écrire ? | `ThresholdAdvisor` |
| support, confiance | quels équipements tombent ensemble ? | `AssociationRules` |
| Jaccard | ces deux alertes sont-elles de même nature ? | `MessageSimilarity` |
| taux lissé bayésien | quelle source de cause a souvent raison ? | `CauseWeightLearning` |
| régression logistique | qui risque de tomber demain ? | `LogisticModel` |
| budget d'erreur | à quelle vitesse perd-on la disponibilité promise ? | `ErrorBudget` |
