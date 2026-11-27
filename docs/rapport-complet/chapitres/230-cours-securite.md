# Cours : la sécurité applicative

Ce chapitre est un **cours** : il explique les mécanismes de sécurité qu'emploie la plateforme comme
on les explique à un étudiant qui ne les a jamais vus, puis dit précisément comment Trans-DIC1 les
applique. Le chapitre 16 reprend ensuite la sécurité du point de vue de la plateforme (qui a droit
à quoi, ce qui entre par le réseau, l'audit).

## Authentifier et autoriser : deux questions différentes

**Authentifier**, c'est répondre à « qui es-tu ? » ; **autoriser**, à « as-tu le droit ? ». On les
confond souvent, et c'est une source classique de failles : une route qui vérifie qu'on est connecté
mais pas qu'on a le bon rôle laisse un lecteur supprimer un équipement. Dans Trans-DIC1, les deux
sont faites par **Spring Security**, une chaîne de filtres qui s'exécute avant chaque contrôleur :

1. un filtre lit le jeton de la requête et établit l'identité (authentification) ;
2. la configuration de la chaîne et les annotations `@PreAuthorize` portées par 35 contrôleurs
   exigent un rôle (autorisation par rôle) ;
3. le service vérifie enfin que l'objet demandé est dans le **périmètre** de la personne (autorisation
   par donnée, port `SiteScope`, ADR 0018). Un NOC du bâtiment A qui demande l'alerte d'un équipement
   du bâtiment B reçoit **404**, et non 403 : on ne lui confirme même pas que l'objet existe.

## Les mots de passe : BCrypt

**Le problème.** Une base volée ne doit pas livrer les mots de passe. On ne les stocke donc jamais :
on stocke une **empreinte** (*hash*), calculée par une fonction à sens unique. À la connexion, on
recalcule l'empreinte du mot de passe présenté et on compare.

**Pourquoi pas SHA-256 ?** Parce qu'il est **rapide** : une carte graphique en calcule des milliards
par seconde, et un attaquant qui a la base essaie tous les mots de passe courants en quelques
minutes. Une fonction de hachage *de mots de passe* doit être **lente exprès** et **salée**.

**BCrypt** fait les deux. Le **sel** est une valeur aléatoire de 128 bits, différente pour chaque
compte et stockée avec l'empreinte : deux comptes au même mot de passe ont deux empreintes
différentes, et les tables précalculées (*rainbow tables*) ne servent à rien. Le **facteur de coût**
(10 par défaut dans Spring, soit 2¹⁰ tours de l'algorithme de dérivation Blowfish) rend chaque essai
coûteux ; on l'augmente quand les machines deviennent plus rapides, sans changer le format. Une
empreinte BCrypt ressemble à `$2a$10$N9qo8uLOickgx2ZMRZoMye…` : version, coût, sel, puis empreinte.

**Dans Trans-DIC1** : `BCryptPasswordEncoder` de Spring Security. S'y ajoutent une politique de mot
de passe (longueur, refus d'un mot de passe qui contient le nom du compte), le **changement
obligatoire au premier login** d'un compte créé par un administrateur, et le **verrouillage
progressif** : après 5 échecs consécutifs, le compte est bloqué 1 minute, puis 2, 4, 8… jusqu'à
30 minutes au plus (`security.login.lock-*`).

## Les jetons : JWT

**Le problème.** HTTP ne garde pas d'état : chaque requête doit prouver qui l'envoie. Renvoyer le mot
de passe à chaque requête serait absurde. On délivre donc à la connexion un **jeton** que le client
présentera ensuite.

**Un JWT** (*JSON Web Token*, RFC 7519) est un jeton **autoporteur** : il contient lui-même les
informations (qui, quel rôle, jusqu'à quand) et une **signature** qui prouve qu'il n'a pas été
modifié. Il a trois parties encodées en Base64URL, séparées par des points :

```
en-tête   {"alg":"HS256","typ":"JWT"}
charge    {"sub":"awa","role":"NOC_OPERATOR","exp":1764240000}
signature HMAC-SHA256(en-tête + "." + charge, clé secrète du serveur)
```

Le serveur n'a besoin d'aucune base pour vérifier un JWT : il recalcule la signature avec sa clé et
regarde la date d'expiration. C'est rapide, mais cela a un revers : **un JWT ne se révoque pas**.
Tant qu'il n'a pas expiré, il est valide, même si le compte vient d'être désactivé. D'où la règle :
un jeton d'accès doit vivre **peu de temps**.

**Dans Trans-DIC1** (`JwtService`) : HS256 écrit à la main en quelques lignes (en-tête, charge,
HMAC), avec une clé fournie par l'environnement, une durée de **15 minutes** (`JWT_EXPIRATION_SECONDS`,
900 par défaut) et une comparaison de signature **en temps constant** (voir plus bas). Le jeton
d'accès est renvoyé dans le **corps** de la réponse et gardé **en mémoire** par l'interface, jamais
dans le `localStorage`, où un script injecté pourrait le lire.

## Rester connecté : le renouvellement avec rotation

**Le problème.** Quinze minutes, c'est court : on ne va pas redemander le mot de passe quatre fois
par heure. On ajoute donc un second jeton, le **jeton de renouvellement** (*refresh token*), qui vit
plus longtemps et ne sert qu'à obtenir un nouveau jeton d'accès.

**Le risque** est le vol de ce second jeton. Trois parades, toutes appliquées (ADR 0005) :

1. **Le cookie `HttpOnly`, `Secure`, `SameSite=Strict`**, limité au chemin `/api/v1/auth`. `HttpOnly`
   : aucun script ne peut le lire. `Secure` : il ne voyage qu'en HTTPS. `SameSite=Strict` : le
   navigateur ne l'envoie pas depuis un autre site (parade au CSRF, voir plus bas). Le chemin : il
   n'accompagne que les appels d'authentification, pas toute l'API.
2. **La rotation** : chaque renouvellement **consomme** le jeton présenté et en délivre un nouveau.
3. **La détection de réutilisation** : les jetons successifs d'une même connexion forment une
   **famille**. Si un jeton déjà consommé est présenté une seconde fois, c'est que deux personnes le
   détiennent — l'utilisateur et un voleur. Le serveur ne sait pas lequel est le bon : il **révoque
   toute la famille**, et les deux doivent se reconnecter. Le voleur perd l'accès, l'utilisateur ne
   perd qu'une connexion.

Côté serveur, chaque session est une ligne en base (`user_session`) qui ne contient que
l'**empreinte SHA-256** du jeton : une base volée ne donne aucun jeton utilisable. La durée maximale
d'une connexion est de 8 heures (`REFRESH_MAX_AGE_SECONDS`), après quoi il faut se reconnecter.
L'administrateur peut révoquer les sessions d'un compte, et le changement de mot de passe révoque
toutes les autres sessions.

## La double authentification : TOTP

**Le principe.** Un mot de passe peut fuiter ; on exige alors une seconde preuve, « quelque chose que
l'on possède » : le téléphone. **TOTP** (*Time-based One-Time Password*, RFC 6238) produit un code à
six chiffres qui change toutes les 30 secondes, **sans aucune communication** entre le téléphone et
le serveur. Comment les deux tombent-ils d'accord ?

1. À l'activation, le serveur tire un **secret** aléatoire et le montre sous forme de QR code
   (`otpauth://totp/…?secret=…&algorithm=SHA1&digits=6&period=30`). Le téléphone le garde.
2. Les deux côtés calculent `T = ⌊heure Unix / 30⌋` — le numéro de la fenêtre de 30 secondes en
   cours. Ils ont la même horloge, donc le même `T`.
3. Code = `HMAC-SHA1(secret, T)`, tronqué dynamiquement à 31 bits puis réduit modulo 10⁶ (RFC 4226,
   HOTP, dont TOTP est la version temporelle).

**Dans Trans-DIC1** (`Totp`, `TwoFactorService`) : implémentation directe de la RFC, compatible avec
Google Authenticator, FreeOTP ou Aegis. Une **fenêtre de ±1 pas** accepte le code précédent et le
suivant (dérive d'horloge du téléphone). La comparaison est en temps constant. L'activation se fait en
trois temps pour qu'on ne puisse pas s'enfermer dehors : on **prépare** (le secret est montré une
seule fois), on **active** en saisissant un premier code — ce qui prouve que le téléphone est bien
configuré —, et on peut **couper** en redonnant son mot de passe. Un téléphone perdu ? Un
administrateur coupe la double authentification du compte, et l'action est auditée. Limite assumée :
le secret TOTP est conservé tel quel en base (il doit pouvoir être relu pour vérifier un code) ; il
n'y a pas encore de codes de secours.

## La connexion unique : OIDC avec PKCE

**OAuth 2.0** est un protocole de **délégation** : un utilisateur autorise une application à agir en
son nom auprès d'un serveur. **OpenID Connect (OIDC)** ajoute dessus l'**identité** : un *ID token*
(un JWT signé par le fournisseur) dit qui est l'utilisateur. C'est ce qui permet la connexion
unique : on se connecte une fois chez le fournisseur d'identité de l'école (Keycloak, Azure AD…), et
toutes les applications font confiance à ses jetons.

**Le flux « code d'autorisation avec PKCE »** est celui recommandé pour une application dans le
navigateur, qui ne peut pas garder de secret :

1. l'interface tire un secret aléatoire, le `code_verifier`, et en calcule l'empreinte, le
   `code_challenge = BASE64URL(SHA-256(code_verifier))` ;
2. elle redirige vers le fournisseur avec le `code_challenge` ;
3. l'utilisateur se connecte chez le fournisseur, qui renvoie un **code** à usage unique ;
4. l'interface échange le code contre les jetons **en présentant le `code_verifier`** ; le
   fournisseur vérifie qu'il correspond au `code_challenge` reçu au début.

Un attaquant qui intercepterait le code (dans une redirection, un journal) ne peut rien en faire sans
le `code_verifier`, resté dans la mémoire du navigateur. **Dans Trans-DIC1** (ADR 0017) : l'interface
est le client public PKCE ; le serveur est un **serveur de ressources** qui valide les jetons du
fournisseur (émetteur, signature par les clés publiques JWKS, expiration) avec le `NimbusJwtDecoder`
de Spring, puis traduit les rôles du fournisseur (`trans-dic1-admin`, `-noc`, `-viewer`) en rôles de
la plateforme. Désactivé par défaut ; la connexion locale reste possible en secours.

## L'annuaire : LDAP et la liaison simple

**LDAP** (*Lightweight Directory Access Protocol*) interroge un **annuaire** : un arbre d'entrées
(personnes, groupes) identifiées par un **nom distingué** (DN), par exemple
`uid=awa,ou=personnel,dc=ept,dc=sn`. Pour vérifier un mot de passe, on fait une **liaison simple**
(*simple bind*) : on se présente à l'annuaire avec le DN et le mot de passe, et il répond oui ou non.
La plateforme ne voit jamais d'empreinte et ne garde aucun mot de passe. Une liaison simple envoie le
mot de passe : elle doit se faire sur **LDAPS** (LDAP dans TLS, port 636) ou après `StartTLS`.

**Dans Trans-DIC1** (ADR 0046) : JNDI, inclus dans le JDK, sans bibliothèque ajoutée. Le compte est
retrouvé par une recherche (filtre configurable), la liaison est faite avec son DN, et ses groupes
donnent son rôle. Un compte est **local ou délégué, jamais les deux** : un compte créé depuis
l'annuaire a un mot de passe local inutilisable, et un compte local n'est jamais transformé en
compte d'annuaire à son insu. Les caractères spéciaux du nom sont échappés dans le filtre de
recherche (parade à l'**injection LDAP**, l'équivalent de l'injection SQL pour un annuaire).

## Limiter le débit : le seau à jetons

**Le problème.** Une page de connexion sans limite permet d'essayer des milliers de mots de passe ;
une route publique sans limite permet de saturer le serveur. On limite donc le nombre de requêtes par
adresse et par unité de temps.

**L'algorithme du seau à jetons** (*token bucket*) : chaque adresse a un seau d'une capacité de *N*
jetons, rempli au rythme de *r* jetons par seconde. Chaque requête prend un jeton ; seau vide, la
requête est refusée (HTTP **429**, *Too Many Requests*, avec l'en-tête `Retry-After`). Il tolère une
courte rafale (jusqu'à *N* requêtes d'un coup) mais borne le débit moyen à *r*. **Dans Trans-DIC1**
: la bibliothèque **Bucket4j**, appliquée à la connexion (10 tentatives par minute et par adresse),
à l'inscription des agents, à la page de statut publique ; les récepteurs syslog, traps et NetFlow
ont chacun leur limiteur par source.

## Le CSRF et l'origine des requêtes

**L'attaque CSRF** (*Cross-Site Request Forgery*) : un site piégé fait envoyer par le navigateur de
la victime une requête vers notre application ; le navigateur y joint automatiquement les cookies.
Si l'authentification reposait sur un cookie, la requête passerait. **Dans Trans-DIC1**, l'API
s'authentifie par un en-tête `Authorization: Bearer`, qu'un site tiers ne peut pas faire poser :
elle est immunisée par construction. Seules les routes de renouvellement s'appuient sur le cookie ;
elles ont deux barrières : `SameSite=Strict`, et une vérification que l'en-tête `Origin` est dans la
liste des origines autorisées (un navigateur envoie toujours `Origin` sur un `POST`).

## Comparer un secret : le temps constant

**L'attaque par mesure du temps.** Une comparaison ordinaire de chaînes s'arrête au **premier
caractère différent**. Un attaquant qui mesure finement le temps de réponse peut donc deviner un
jeton caractère par caractère : la réponse est un peu plus lente quand le premier caractère est bon.
La parade est de comparer **tous** les octets, quoi qu'il arrive, en un temps qui ne dépend pas de
l'endroit de la différence.

**Dans Trans-DIC1** : `MessageDigest.isEqual` du JDK, partout où l'on compare un secret — signature
d'un JWT, code TOTP, jeton de la page `/actuator/prometheus`, nom de sécurité d'un trap SNMPv3. Les
jetons d'agent, de proxy, d'inscription et d'API sont gardés sous forme d'**empreinte SHA-256** et
retrouvés par cette empreinte : la comparaison porte sur des empreintes, et la base ne contient
jamais un jeton utilisable.

## Les secrets : des références, pas des valeurs

Un secret (mot de passe SMTP, communauté SNMP, jeton d'hyperviseur, adresse d'un webhook) n'est
**jamais écrit en base ni dans Git**. On écrit à sa place une **référence** : `env:SNMP_COMMUNITY_CORE`.
Au moment de s'en servir, `SecretResolver` lit la variable d'environnement correspondante. Ainsi :

- une sauvegarde de la base ne contient aucun secret ;
- l'API, les écrans et les journaux ne montrent que la référence ;
- changer un secret, c'est changer une variable et redémarrer, sans toucher aux données.

Les **jetons** que la plateforme fabrique elle-même (inscription d'agent, API, lien de
réinitialisation) suivent la règle inverse : ils sont montrés **une seule fois**, à leur création,
puis seule leur empreinte est gardée.

## Le SSRF : empêcher le serveur de servir d'intermédiaire

**L'attaque SSRF** (*Server-Side Request Forgery*) : on fait faire au serveur une requête qu'on ne
pourrait pas faire soi-même. Une sonde HTTP configurée vers `http://169.254.169.254/` (le service de
métadonnées d'un nuage) ou vers `http://localhost:5432` ferait du serveur de supervision un tremplin
vers le réseau interne. **Dans Trans-DIC1** (ADR 0019, 0055) : l'adresse d'une sonde ou d'un
hyperviseur est **résolue puis vérifiée** avant chaque connexion (`ProbeTargetGuard`) — refus des
adresses de bouclage, lien-local (dont 169.254.169.254, les métadonnées des nuages), multidiffusion
et non spécifiées. Le réseau local privé reste autorisé : c'est la cible normale d'une sonde. Le
DNS est résolu **une fois**, et c'est l'adresse vérifiée qui est contactée, pas le nom : sans cela,
un DNS piégé pourrait répondre une adresse autorisée à la vérification puis `127.0.0.1` à la
connexion (*DNS rebinding*). Le connecteur d'hyperviseur, plus strict, vérifie toujours le certificat
TLS (pas d'option « ignorer le certificat »).

## Les en-têtes de sécurité HTTP

Deux Nginx se succèdent en production. Le **proxy TLS** (conteneur `proxy`, le seul exposé) termine
HTTPS en **TLS 1.2 et 1.3 seulement**, sans tickets de session, cache les versions (`server_tokens
off`) et pose **HSTS** (`Strict-Transport-Security: max-age=31536000; includeSubDomains` : le
navigateur n'acceptera plus jamais ce site en HTTP clair pendant un an). Il **remplace**
`X-Forwarded-For` au lieu de le compléter : le client ne peut pas choisir l'adresse que le serveur
utilisera pour limiter ses tentatives de connexion. Il bloque `/actuator/*` sauf l'état de santé, et
limite la page de statut publique à 60 requêtes par minute et par adresse. Le **Nginx de
l'interface** ajoute `X-Content-Type-Options: nosniff` (un texte ne devient pas un script),
`X-Frame-Options: DENY` (pas d'affichage dans un cadre : parade au *clickjacking*) et
`Referrer-Policy: strict-origin-when-cross-origin`. La documentation interactive de l'API (Swagger)
est coupée en production. **Limite connue** : pas encore de `Content-Security-Policy`, qui
restreindrait l'origine des scripts ; c'est inscrit dans la liste des risques.

## Résumé : la défense en profondeur

Aucune de ces mesures ne suffit seule ; leur empilement fait qu'une faille isolée ne suffit pas à
l'attaquant. Un jeton d'accès volé expire en 15 minutes ; un cookie volé est détecté à sa
réutilisation ; une base volée ne contient ni mot de passe, ni jeton, ni secret ; un mot de passe
volé ne suffit pas si la double authentification est active ; un compte compromis ne voit que ses
sites ; et tout ce qu'il fait est dans le journal d'audit.
