# Cours : les données, les tâches et le temps réel

Une plateforme de supervision écrit sans arrêt (des milliers de mesures par minute), lit beaucoup
(tableaux de bord, courbes, rapports), doit réagir en quelques secondes et ne rien perdre. Ce
chapitre explique les techniques qui le permettent : la base relationnelle et ses migrations, le
partitionnement, les résumés, les tâches planifiées sous verrou, la file d'envoi (*outbox*), le
relais par `LISTEN/NOTIFY` et la diffusion en direct par SSE.

## PostgreSQL, et pourquoi pas une base de séries temporelles

Une **base de séries temporelles** (InfluxDB, Prometheus, TimescaleDB) est faite pour ranger des
mesures horodatées. Elle aurait été un choix défendable. Nous avons gardé **PostgreSQL seul** (ADR
0004) pour trois raisons :

1. **Une seule base à exploiter**, sauvegarder et restaurer, pour une petite équipe. Les mesures
   vivent à côté de l'inventaire, des alertes et des comptes, et une même transaction peut écrire
   une mesure et ouvrir l'alerte qu'elle déclenche.
2. **Le volume tient** : environ 200 équipements × 20 indicateurs × 1 mesure par minute, soit
   moins de 6 millions de lignes par jour, ce que PostgreSQL absorbe sans peine avec le
   partitionnement et les résumés décrits ci-dessous.
3. **Les jointures** : « la moyenne du processeur des serveurs du bâtiment A en maintenance la
   semaine dernière » est une requête SQL ordinaire ; dans une base de séries, c'est un export et un
   script.

## Le modèle relationnel et JPA

Les tables sont décrites par des **entités JPA** (Java Persistence API), des classes Java annotées
(`@Entity`, `@ManyToOne`…) qu'**Hibernate** traduit en SQL. Un dépôt Spring Data
(`interface AlertRepository extends JpaRepository<Alert, UUID>`) fournit les opérations courantes et
des requêtes dérivées du nom de la méthode (`findByStateOrderByOpenedAtDesc`). Pour les lectures
lourdes (rapports, diagnostic, statistiques), les modules écrivent du **SQL direct** par
`JdbcTemplate` : une agrégation sur un mois de mesures s'écrit mieux en SQL qu'en objets.

Quelques règles du projet :

- **Identifiants UUID** pour les objets métier : générés par l'application, non devinables, et
  stables d'un environnement à l'autre.
- **Horodatage en UTC** (`TIMESTAMP WITH TIME ZONE`) partout ; le fuseau de Dakar n'intervient qu'à
  l'affichage et pour les créneaux horaires des normales.
- **Pas de suppression physique** pour ce qui fait l'historique : un équipement est archivé, une
  alerte est archivée ; seule la suppression « définitive » explicite efface.
- **Les invariants sont aussi en base** : clés étrangères, contraintes `CHECK`, et **index uniques
  partiels** (`CREATE UNIQUE INDEX … WHERE state IN ('OPEN','IN_PROGRESS')` : une seule alerte
  active par occurrence). Le code peut se tromper, la base refuse.

## Les migrations : Flyway

**Le problème.** Le schéma évolue à chaque fonctionnalité. Il faut que la base de développement, celle
des tests et celle de production aient **exactement** le même schéma, et qu'on sache passer de
l'une à l'autre sans manipulation manuelle.

**Flyway** applique des scripts SQL numérotés (`V1__…sql` à `V65__edr_postes.sql`) dans l'ordre, une
seule fois chacun. Il tient dans la table `flyway_schema_history` la liste des scripts appliqués et
leur **somme de contrôle**. Au démarrage, il applique les nouveaux scripts ; si un script déjà
appliqué a été modifié, il **refuse de démarrer** (c'est ce qui protège la production d'une
divergence silencieuse). Une migration ne se modifie donc jamais : on en écrit une nouvelle. Le même
dossier est appliqué en développement, en test (sur un vrai PostgreSQL embarqué) et en production.

## Le partitionnement de la table des mesures

**Le problème.** Une table de plusieurs centaines de millions de lignes devient lente à interroger,
et surtout à **purger** : `DELETE FROM metric WHERE measured_at < …` sur des millions de lignes
verrouille, gonfle les journaux de transaction et laisse des trous à nettoyer (`VACUUM`).

**Le partitionnement déclaratif** de PostgreSQL découpe une table logique en tables physiques selon
une clé. La table `metric` est partitionnée **par mois** sur la date de mesure (migration V9) :

```sql
CREATE TABLE metric (...) PARTITION BY RANGE (collected_at);
CREATE TABLE metric_2026_11 PARTITION OF metric
  FOR VALUES FROM ('2026-11-01') TO ('2026-12-01');
```

Deux bénéfices. **L'élagage** (*partition pruning*) : une requête sur les dernières 24 heures ne lit
que la partition du mois. **La purge instantanée** : supprimer un mois, c'est `DROP TABLE` d'une
partition, une opération qui ne dure qu'un instant quelle que soit sa taille. `MetricPartitionService`
crée les partitions **trois mois à l'avance** (une mesure ne doit jamais arriver sans partition pour
l'accueillir ; une partition par défaut rattrape quand même l'imprévu).

## Les résumés horaires et la rétention

Une courbe sur un an n'a pas besoin des 525 600 mesures d'un indicateur ; elle a besoin de 8 760
moyennes horaires. `metric_hourly` garde, pour chaque heure, le **minimum, la moyenne, le maximum
et le nombre** de mesures. Les écrans d'historique choisissent le pas selon la période demandée
(`MetricHistoryService`) : mesures brutes jusqu'à 6 heures, puis regroupements par 5 minutes, par
heure ou par jour, sans jamais dépasser 5 000 points par courbe ni 400 jours de période. La **rétention** suit :

| Donnée | Conservation par défaut |
| --- | --- |
| mesures brutes (`metric`) | 30 jours |
| résumés horaires (`metric_hourly`) | 13 mois (une année complète, plus un mois pour comparer d'une année sur l'autre) |
| événements syslog et traps | 30 jours |
| événements de sécurité | 30 jours |
| flux NetFlow agrégés | 7 jours |
| audit, alertes, incidents | pas de purge automatique |

On garde le minimum et le maximum et pas seulement la moyenne parce qu'une moyenne **cache les
pics** : un disque plein dix minutes par heure a une moyenne horaire rassurante.

## Les tâches planifiées et leur verrou

Beaucoup de traitements sont périodiques : collecte SNMP, sondes, résumés horaires, détections
d'anomalies, purge, rapports planifiés. Ils sont déclenchés par `@Scheduled` de Spring (un intervalle
ou une expression *cron*). **Le problème** : si l'on lance deux instances du serveur pour la
disponibilité, chaque tâche tournerait deux fois — deux collectes, deux rapports envoyés.

**`JobGuard`** résout cela par un **verrou en base** : avant d'exécuter, une instance tente de
prendre une ligne de verrou par une seule instruction atomique (`INSERT INTO job_lock … ON
CONFLICT (name) DO UPDATE … WHERE job_lock.locked_until <= now`). Une seule y parvient ;
les autres sautent ce passage. Le verrou **expire de lui-même** (`lockAtMost`) : si l'instance qui le
tient meurt, la tâche n'est pas bloquée pour toujours. Chaque exécution (succès, échec, ignorée,
durée) est enregistrée et exposée en métriques, ce qui permet de **superviser les tâches de la
supervision** : une tâche qui échoue en boucle se voit sur le tableau Grafana.

## La file d'envoi : le motif *outbox*

**Le problème de la double écriture.** Quand une alerte s'ouvre, il faut (1) l'écrire en base et
(2) prévenir quelqu'un. Si l'on envoie le courriel puis que la transaction échoue, on a prévenu d'une
alerte qui n'existe pas. Si l'on valide la transaction puis que l'envoi échoue (serveur de courriel
coupé), l'alerte existe et personne ne le sait. Il n'existe pas de transaction commune à une base et
à un serveur SMTP.

**Le motif *outbox*** contourne le problème : dans **la même transaction** que l'alerte, on écrit une
ligne « notification à envoyer » dans une table de la base. Les deux réussissent ou échouent
ensemble. Puis un traitement séparé lit la table, envoie, et marque la ligne envoyée — ou la remet
à plus tard en cas d'échec. Le résultat est une livraison **au moins une fois**, jamais zéro.

**Dans Trans-DIC1**, deux files suivent ce motif :

- **les notifications** (`notification`, `notification_attempt`) : une ligne par destinataire et par
  canal (courriel, webhook, Teams, Slack, Telegram, syslog vers un SIEM), envoyée par lots de 50,
  avec **3 tentatives** espacées (60 secondes, puis davantage) ; chaque tentative et son erreur sont
  visibles à l'écran **Canaux**, et un administrateur peut relancer un envoi échoué ;
- **les événements internes** (`event_outbox`) : « une alerte a changé », « une mesure est arrivée »,
  relayés aux autres instances (section suivante). L'événement porte un identifiant unique, ce qui
  rend sa republication sans danger (le consommateur ignore un doublon).

## Le relais entre instances : `LISTEN/NOTIFY`

**Le problème.** Avec deux instances du serveur, un navigateur connecté à l'instance A doit voir une
alerte ouverte par l'instance B. Il faut un **bus de messages** entre instances. Kafka ou RabbitMQ
le feraient, au prix d'un serveur de plus à installer et surveiller.

**PostgreSQL en a un** : `NOTIFY canal, 'message'` envoie un message à toutes les connexions qui ont
fait `LISTEN canal`. Il a une propriété précieuse : le message n'est émis **qu'à la validation** de
la transaction qui l'envoie, jamais si elle est annulée. **Dans Trans-DIC1** (ADR 0016) :
`EventRelay` lit chaque seconde les lignes non publiées de `event_outbox`, les publie par `NOTIFY` sur
le canal `trans_dic1_events` dans l'ordre, et les marque publiées **dans la même transaction**. Si la
publication échoue, rien n'est marqué et le passage suivant réessaie. `EventSubscriber`, sur chaque
instance, écoute le canal et redistribue localement. Les lignes publiées sont purgées après deux
jours. Le relais est désactivable (`broker.enabled`) pour une installation à une seule instance.

## La diffusion en direct : SSE

**Le besoin.** Le tableau de bord du NOC doit changer **sans recharger la page** quand une alerte
s'ouvre. Trois techniques existent :

| Technique | Principe | Pour nous |
| --- | --- | --- |
| interrogation périodique | le navigateur redemande toutes les *n* secondes | simple mais lent et coûteux |
| **SSE** (*Server-Sent Events*) | une réponse HTTP qui ne se termine pas ; le serveur y écrit un événement quand il veut | **retenu** : sens unique serveur → navigateur, c'est exactement notre besoin |
| WebSocket | canal bidirectionnel permanent | inutilement complexe : le navigateur n'a rien à pousser |

Un flux SSE est du texte simple sur une connexion HTTP ordinaire (`Content-Type:
text/event-stream`), qui traverse les proxys sans configuration particulière :

```
event: alerts
data: {"type":"OPENED"}

: ping
```

Le navigateur l'ouvre avec `new EventSource(url)` et **se reconnecte tout seul** si la connexion
tombe. **Dans Trans-DIC1** : `LiveController` ouvre le flux (authentifié), `LiveUpdateService`
garde les abonnés (200 au plus, flux renouvelé toutes les 30 minutes) et leur envoie un **signal
sans donnée** — « les alertes ont changé ». C'est un choix de sécurité : l'écran qui reçoit le signal
**recharge par l'API**, et c'est l'API qui applique le rôle et le périmètre de la personne. Le flux
ne peut donc rien divulguer, même à un écran ouvert par un compte d'un autre site. Le signal ne part
qu'**après la validation** de la transaction (`@TransactionalEventListener(AFTER_COMMIT)`) : l'écran
qui recharge y trouve déjà le changement, et une transaction annulée ne déclenche rien. Un
commentaire `ping` toutes les 25 secondes empêche les proxys de couper une connexion inactive.

## Le chemin complet d'un changement

En réunissant ces pièces, voici ce qui se passe entre l'arrivée d'une mesure et le changement à
l'écran d'un opérateur connecté à une autre instance :

1. la mesure est validée et écrite dans la partition du mois ;
2. l'évaluation ouvre une alerte ; **dans la même transaction**, une notification et un événement
   interne sont écrits dans leurs files ;
3. à la validation, `EventRelay` publie l'événement par `NOTIFY` dans la seconde ;
4. `EventSubscriber`, sur l'autre instance, le reçoit et le passe à `LiveUpdateService` ;
5. qui envoie le signal dans le flux SSE de chaque navigateur ouvert ; chaque écran recharge
   alors ses données par l'API, qui ne lui rend que ce que son périmètre autorise ;
6. pendant ce temps, la file de notifications envoie le courriel ou le message Telegram, et réessaie
   si besoin.

Aucune étape ne peut perdre l'information sans que ce soit visible : une ligne non publiée reste
dans la table, une notification en échec reste dans la file avec son erreur.
