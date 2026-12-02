# ADR-0002 — Construire Trans-DIC1 plutôt qu'adopter une solution de supervision existante

- Statut : acceptée ; périmètre élargi depuis, voir les mises à jour
- Date : 2026-10-28

## Contexte

Des outils open source couvrent déjà l'essentiel du besoin : Zabbix (collecte, alertes, tableaux de bord, passage à l'échelle par proxys), LibreNMS (découverte SNMP automatique, mise en route rapide) ou la combinaison Prometheus + `snmp_exporter` + Grafana pour la visualisation. Les comparatifs consultés ne justifient pas un développement sur mesure pour le seul besoin technique de supervision. Ils ne traitent pas non plus le cas d'un projet de fin d'études.

Cette question sera posée en soutenance et lors de la revue par le CRI. Elle doit avoir une réponse écrite.

## Options

| Option | Avantages | Limites |
| --- | --- | --- |
| A. Adopter Zabbix ou LibreNMS | Fonctionnel dès le premier jour, communauté, modèles d'équipements | Pas de valeur de conception pour le projet, personnalisation limitée du cycle de vie des alertes et des rôles EPT |
| B. Prometheus + Grafana | Visualisation très riche, stockage séries temporelles éprouvé | Assemblage de plusieurs outils, pas de gestion d'inventaire ni de cycle d'incident prise en charge/résolution |
| C. Construire Trans-DIC1 | Cycle d'alerte, rôles, audit et rapports adaptés au CRI, objet d'étude du projet | Coût de développement et de maintenance, couverture protocolaire plus étroite |
| D. Hybride : construire le métier, réutiliser des briques | Réutiliser une bibliothèque SNMP et PostgreSQL plutôt que réécrire les protocoles | Dépendances à choisir et à maintenir |

## Décision

Retenir **l'option D**. Trans-DIC1 reste une application sur mesure, car son objet est l'inventaire, le cycle de vie des alertes (`OUVERTE` → `PRISE_EN_CHARGE` → `RESOLUE` → `ARCHIVEE`), les rôles, l'audit et les rapports propres à l'EPT. Les protocoles et le stockage ne sont pas réécrits : bibliothèque SNMP existante, PostgreSQL, Spring Security.

## Périmètre explicitement exclu

Pas de découverte automatique du réseau, pas de bibliothèque de modèles par constructeur, pas de supervision de milliers d'équipements. Au-delà de ce périmètre, Zabbix ou LibreNMS redeviennent le bon choix.

## Conséquences

- La justification est écrite pour la soutenance.
- Le rapport doit comparer Trans-DIC1 à Zabbix et LibreNMS sur des critères mesurables : fonctions couvertes, effort de mise en route, limites.
- À vérifier avec le CRI : Zabbix ou LibreNMS sont-ils déjà en place ? Si oui, Trans-DIC1 doit pouvoir cohabiter, par exemple en important des mesures.
- Sources : [Zabbix vs LibreNMS](https://industrialmonitordirect.com/blogs/knowledgebase/zabbix-vs-librenms-network-monitoring-system-comparison), [Zabbix vs Grafana](https://last9.io/blog/zabbix-vs-grafana.md), [collecteurs SNMP auto-hébergés](https://www.pistack.xyz/posts/2026-04-26-snmp-collectors-snmp-exporter-snmpcollector-telegraf-self-hosted-guide-2026/).

## Mise à jour du 2026-11-03

Le périmètre exclu ci-dessus ne tient plus pour les contrôles de disponibilité : Trans-DIC1 sait maintenant lancer des sondes ICMP, TCP, HTTP, HTTPS et de certificat TLS depuis le serveur, sans agent ni SNMP ([ADR-0019](0019-sondes-actives.md), écart G1 du benchmark). La conclusion de la décision reste la même : Zabbix et LibreNMS demeurent plus complets en largeur (découverte, modèles par constructeur, sondes déportées, scénarios web, DNS) et en échelle, et redeviennent le bon choix au-delà du périmètre de l'EPT. Le texte d'origine est conservé tel qu'il a été décidé.

## Mise à jour du 2026-12-01

Le périmètre exclu n'a pas été tenu, et pas seulement pour les sondes. Les trois exclusions écrites ci-dessus ont été franchies ensuite :

- la découverte automatique du réseau (FEAT-07, migration V18, [discovery-and-import.md](../devops/discovery-and-import.md)) ;
- une bibliothèque de modèles par constructeur ([ADR-0022](0022-modeles-equipement.md), migration V33) ;
- les proxys de collecte par site ([ADR-0047](0047-proxys-de-collecte.md), migration V56), qui relèvent du passage à l'échelle que l'exclusion « pas de supervision de milliers d'équipements » écartait.

C'est un écart avec la décision, pas une évolution qu'elle prévoyait. Ces fonctions existent déjà, éprouvées et maintenues, dans Zabbix et LibreNMS. Les reconstruire ajoute du code à maintenir (OID par constructeur, balayage du réseau, tampon hors ligne et reprise des proxys) alors qu'aucun modèle n'a été validé sur du matériel (risque R12) et que la découverte reste désactivée tant que le CRI n'a autorisé aucune plage (risque R3). Surtout, ce code ne sera pas maintenu par l'équipe du projet mais par le CRI après son départ : chaque fonction ajoutée hors du périmètre augmente ce qu'il devra comprendre, corriger et mettre à jour.

La conclusion de la décision ne change pas : au-delà du périmètre de l'EPT, Zabbix ou LibreNMS restent le bon choix. Le choix final dépend de deux réponses attendues du CRI, questions Q30 (quels outils de supervision sont déjà en place) et Q32 (qui maintiendra la plateforme après le départ de l'équipe) de la liste préparée pour la réunion avec le CRI, sans réponse à ce jour. Si un Zabbix ou un LibreNMS est déjà exploité, ou si personne au CRI ne peut reprendre le code, mieux vaut cohabiter avec cet outil ou l'adopter, en réduisant Trans-DIC1 à ce qui lui est propre (cycle de vie des alertes, rôles, audit, rapports), que de continuer à élargir son périmètre.

Le statut passe de « proposée » à « acceptée ; périmètre élargi depuis » : l'option D a bien été appliquée (métier construit, protocoles et stockage réutilisés), mais pas le périmètre qui l'accompagnait. Le texte d'origine est conservé tel qu'il a été décidé.
