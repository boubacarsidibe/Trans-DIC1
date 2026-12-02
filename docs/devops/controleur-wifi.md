# Contrôleur Wi-Fi : l'état des bornes et leur relance après une coupure

La plateforme lit le contrôleur Wi-Fi (UniFi Network) sans agent : toutes les 2 minutes, l'état de chaque borne, ses clients, l'occupation de ses canaux et ses BSSID. Après une coupure de courant, elle fait le bilan des bornes revenues et peut relancer, par le contrôleur, celles restées muettes. Le choix est expliqué dans l'[ADR 0062](../adr/0062-supervision-wifi.md), qui amende l'[ADR 0057](../adr/0057-correction-a-distance-enrichie.md) pour cette seule action.

UniFi est le seul adaptateur écrit. Les autres marques passeront par le même port (`WifiControllerSource`).

## 1. Préparer le contrôleur (une fois)

Dans UniFi Network, créer **deux clés d'API locales** :

- une clé de **lecture**, pour la collecte ;
- une clé de **redémarrage**, facultative, pour la seule relance des bornes. Sans elle, la plateforme dit quelle borne relancer, mais ne le fait pas.

Les clés ne vont jamais dans la plateforme : elles vont dans l'environnement du serveur Trans-DIC1, par exemple :

```text
UNIFI_CAMPUS_READ=<clé de lecture>
UNIFI_CAMPUS_RESTART=<clé de redémarrage>
```

puis redémarrer le backend. Dans la plateforme, on ne saisit que les **références** `env:UNIFI_CAMPUS_READ` et `env:UNIFI_CAMPUS_RESTART`, qui doivent être différentes.

Certificat : le contrôleur utilise souvent un certificat auto-signé. Coller le certificat **de l'autorité** (PEM, jamais de clé privée) dans le réglage. Le certificat et le nom d'hôte sont toujours vérifiés ; les redirections ne sont jamais suivies.

## 2. Déclarer le contrôleur

Par l'API, réservée aux administrateurs (`/api/v1/wifi/controleurs`, voir `docs/api/openapi.yaml`) :

```json
{
  "name": "UniFi campus",
  "siteId": "<site>",
  "kind": "UNIFI",
  "baseUrl": "https://unifi.ept.sn",
  "controllerSite": "default",
  "readTokenRef": "env:UNIFI_CAMPUS_READ",
  "restartTokenRef": "env:UNIFI_CAMPUS_RESTART",
  "caCertificate": "-----BEGIN CERTIFICATE-----…",
  "equipmentId": "<équipement du contrôleur>",
  "vmEquipmentId": "<VM qui l'héberge, si elle est vue par l'hyperviseur>",
  "intervalSeconds": 120,
  "autoRestartAfterPowerReturn": false
}
```

`POST /{id}/test` essaie la connexion sans rien écrire ; `POST /{id}/passage` lance un passage tout de suite.

L'adresse passe par la même garde anti-SSRF que les sondes. Une adresse en HTTP est refusée.

## 3. Ce que fait chaque passage

- Une borne est reconnue par son adresse MAC, sinon par son adresse IP (sa MAC est alors retenue). Une borne **inconnue est proposée**, jamais créée : la liste est dans `GET /{id}/propositions`.
- Mesures par borne : `ap.connected` (100/0), `ap.clients`, `ap.channel.util.2g`, `ap.channel.util.5g`, `ap.uptime`, `ap.satisfaction`. Les tables de clients ne sont jamais lues.
- Borne déconnectée du contrôleur → alerte de collecte sur la borne.
- Contrôleur injoignable 3 passages de suite → **une seule** alerte, sur l'équipement du contrôleur ; les bornes, dont on ne sait alors rien, ne sont pas touchées. Une clé refusée n'ouvre pas d'alerte de panne : c'est une erreur de réglage, affichée dans `lastError`.

Écran : **Parc → Wi-Fi**, onglet Bornes ; la grille heure × jour de l'onglet Rapport montre quand les bornes saturent.

## 4. Après une coupure de courant

1. **Détection** : un retour de courant est noté quand 3 équipements distincts d'un site redémarrent en 10 minutes (trap `coldStart`/`warmStart`, ou `system.uptime` qui retombe), ou quand un onduleur repasse sur le secteur (`ups.input.voltage` ≥ 180 V après moins de 100 V). Les vagues suivantes de la même coupure ne refont pas de fait. Réglages par site : colonnes `power_return_reboots`, `power_return_window_minutes`, `power_return_review_minutes` de la table `site`.
2. **Bilan**, 10 minutes après : chaque borne du site est revenue, muette, ou inconnue (contrôleur lui-même sans réponse depuis la coupure : on ne relance rien sur sa foi). Sans contrôleur, la sonde ICMP de la borne sert. Une borne en maintenance est ignorée. Au moins une borne muette → une seule alerte « Wi-Fi non revenu après coupure » pour le site, avec les noms. Onglet **Après coupure**.
3. **Relance** des bornes muettes par le contrôleur :
   - automatique seulement si `autoRestartAfterPowerReturn` est vrai ; sinon, et pour toute demande manuelle (`POST /api/v1/wifi/bornes/{id}/relance`), approbation par un **autre administrateur** que le demandeur (onglet Bornes) ;
   - 2 relances automatiques par borne et par 24 h, puis approbation imposée ;
   - vérification 5 minutes après : borne revenue → efficace ; sinon inefficace, alerte pour l'astreinte et approbation imposée pour la suivante ;
   - 5 relances en même temps au plus par site, les suivantes attendent ;
   - contrôleur injoignable → les bornes attendent son retour, et la relance de sa VM est demandée à l'hyperviseur (sous approbation, page Hyperviseurs) si `vmEquipmentId` est renseigné.
   Jamais un commutateur, un routeur ni le contrôleur lui-même. Chaque demande, décision et résultat est au journal d'audit (`AP_RESTART_REQUESTED`, `AP_RESTART_FORCED_APPROVAL`, `AP_RESTART_DONE`).

## Limites

- Aucun essai contre un contrôleur UniFi réel : l'adaptateur est testé contre un faux serveur HTTPS qui rejoue des réponses enregistrées.
- Pas encore d'écran d'administration des contrôleurs : la déclaration se fait par l'API.
