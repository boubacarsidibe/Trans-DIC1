# Capteur Wi-Fi : mesurer le Wi-Fi comme un élève

Un capteur est un petit boîtier Linux (Raspberry Pi ou mini-PC avec une carte Wi-Fi) posé dans une salle, sur lequel tourne l'agent Trans-DIC1. Toutes les 5 minutes, il se connecte au Wi-Fi des élèves, obtient une adresse, résout un nom, ouvre une page (l'ENT par exemple) et mesure les pertes vers la passerelle. Il voit donc ce que voit un élève, alors qu'une borne qui répond au ping peut très bien ne servir personne. Le choix est expliqué dans l'[ADR 0062](../adr/0062-supervision-wifi.md).

## 1. Préparer le boîtier (une fois par capteur)

- Une distribution Linux avec `iw`, `ip`, `ping` et NetworkManager (`nmcli`).
- Un **compte Wi-Fi dédié** au capteur, jamais celui d'un élève ou d'un agent : il apparaît dans les journaux du contrôleur et peut être révoqué seul.
- Le boîtier est relié à la plateforme par un **autre chemin** que le Wi-Fi mesuré (câble, ou second réseau) quand c'est possible ; sinon, l'agent garde ses relevés en file pendant la panne et les envoie au retour, avec leur heure d'origine.
- Installer l'agent comme indiqué dans [agent.md](agent.md).

## 2. Déclarer le capteur dans la plateforme

Dans **Équipements → Ajouter** : type « Capteur Wi-Fi », la **zone** (« Amphi 2 », « Bibliothèque »… obligatoire) et, si on la connaît, l'adresse MAC du boîtier. Les capteurs d'une même zone se regroupent : la zone est « en panne » quand tous échouent, « perturbée » quand certains échouent.

## 3. Activer la mesure dans l'agent

Dans `agent.conf`, section `[wifi]` (lue seulement depuis le fichier, jamais depuis l'environnement) :

```ini
[wifi]
enabled = true
interface = wlan0
target_url = https://ent.ept.sn/
gateway = 10.20.0.1
interval = 300
full_cycle_every = 3
reconnect_command = nmcli --wait 0 device reconnect wlan0
```

`gateway` vide : la passerelle par défaut de l'interface. Une fois sur trois (`full_cycle_every`), le capteur se reconnecte complètement pour mesurer le temps d'association et d'obtention d'adresse ; les autres fois, il mesure sans couper la connexion.

## 4. Ce qui est mesuré

| Mesure | Unité | Sens |
| --- | --- | --- |
| `wifi.ok` | 100 / 0 | tout le parcours a réussi |
| `wifi.fail.step` | code | étape en échec : 1 association, 2 adresse (DHCP), 3 nom (DNS), 4 page |
| `wifi.signal` | dBm | force du signal reçu |
| `wifi.link.rate` | Mbit/s | débit négocié avec la borne |
| `wifi.assoc.time`, `wifi.dhcp.time`, `wifi.dns.time`, `wifi.http.time` | ms | durée de chaque étape |
| `wifi.gateway.latency`, `wifi.gateway.loss` | ms, % | qualité du lien jusqu'à la passerelle |

Le capteur envoie aussi le BSSID de la borne à laquelle il est associé : la plateforme le rattache à la borne inventoriée (par les BSSID lus sur le contrôleur, sinon par le préfixe de l'adresse MAC). Aucune donnée sur les autres appareils n'est lue ni envoyée.

Quatre règles d'alerte sont livrées **inactives** (« Wi-Fi inaccessible depuis la zone », « Signal Wi-Fi faible », « Connexion Wi-Fi lente », « Pertes Wi-Fi élevées ») : les activer dans **Règles d'alerte** une fois les seuils vérifiés sur place.

## 5. Où le voir

- **Parc → Wi-Fi**, onglet Zones : l'état de chaque zone et le dernier relevé de chaque capteur.
- **Pages de statut** : composant de type « Zone Wi-Fi ».
- Onglet Rapport : la part du temps sans Wi-Fi et le signal médian par zone, sur 30 jours.

## Limites

- Non essayé sur un boîtier réel depuis le poste de développement : les tests rejouent des sorties de commandes enregistrées.
- Un capteur mesure un point de la salle, pas la couverture entière : en poser deux dans les grandes salles.
