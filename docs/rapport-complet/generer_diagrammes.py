"""Construit le chapitre « Les diagrammes de conception » du rapport complet à partir des fichiers
Mermaid de docs/architecture/diagrams : chaque diagramme est recopié tel quel, précédé de son
commentaire. Usage : python -I generer_diagrammes.py (relancer après une modification d'un .mmd)."""
from pathlib import Path

ICI = Path(__file__).resolve().parent
SRC = ICI.parent / "architecture" / "diagrams"
SORTIE = ICI / "chapitres" / "130-diagrammes-conception.md"

INTRO = """# Les diagrammes de conception

Ce chapitre reprend **tous les diagrammes produits pendant la conception** (dossier
`docs/architecture/diagrams`, format Mermaid), dans l'ordre où ils ont été faits : d'abord les cas
d'utilisation, puis le domaine, les séquences, les activités, les états, les composants, le
déploiement, les données, les vues C4 et les paquets. Ils sont recopiés **sans retouche**, tels
qu'ils sont dans le dépôt : ce chapitre montre la démarche, pas seulement le résultat.

Il faut les lire avec leur date. Les premiers datent du Sprint 0 (octobre 2026) et décrivent une
**cible** ; certains éléments ont changé depuis (par exemple, le collecteur séparé envisagé dans le
modèle de conception est resté un module du serveur, et Zabbix, cité comme source possible, a été
écarté par l'ADR 0002). Le **chapitre 5** donne les diagrammes UML de l'**état implémenté** ; la
comparaison des deux est elle-même un résultat : elle montre ce que la réalisation a confirmé, et ce
qu'elle a corrigé.

| Famille | Fichiers | Statut |
| --- | --- | --- |
| Cas d'utilisation | `01-use-cases/*.mmd` | validés après l'entretien métier (issue #5) |
| Domaine et conception | `02-domain/*.mmd` | cible du Sprint 0, confirmée dans ses grandes lignes |
| Séquences | `03-sequences/*.mmd` | jeu canonique, implémenté |
| Activités et états | `04-activities`, `05-states` | implémentés (états enrichis depuis) |
| Composants, déploiement, paquets | `06`, `07`, `10` | cible, puis état du code |
| Données | `08-data/erd-target.mmd` | cible ; le schéma réel compte 65 migrations |
| C4 | `09-c4/*.mmd` | état du code au 1er novembre 2026 |

Trois fichiers ne sont pas reproduits : `persistence-model-uml.mmd` (le modèle des 60 classes
persistées, large de près de neuf mètres une fois rendu, remplacé ici par les trois diagrammes de
classes lisibles du chapitre 5) et les deux diagrammes de déploiement au format `architecture-beta`,
que la version de Mermaid employée pour ce rapport ne sait plus lire (leur contenu est repris par
`trans-dic1-target.mmd` et par le diagramme de déploiement du chapitre 2).
"""

# (titre de section, [(fichier, titre, commentaire, grand)])
SECTIONS = [
    ("Les cas d'utilisation", [
        ("01-use-cases/trans-dic1-use-cases.mmd", "Cas d'utilisation de Trans-DIC1 (jeu canonique)",
         "Le diagramme de référence, validé après l'entretien métier. Trois rôles humains liés par "
         "**généralisation** : le Lecteur consulte, l'Opérateur NOC hérite de tout ce que fait le Lecteur "
         "et traite en plus les alertes et l'inventaire, l'Administrateur hérite du NOC et gère en plus "
         "les comptes et les réglages globaux. L'agent Trans-DIC1 et le service de courriel sont des "
         "**acteurs secondaires** (des systèmes). Un équipement n'est **pas** un acteur : il ne prend "
         "aucune initiative vis-à-vis du système, il est interrogé ou observé.", True),
        ("01-use-cases/validated-global-use-cases.mmd", "Vue globale validée",
         "La même frontière vue de haut : neuf objectifs métier (accéder à son compte, consulter la "
         "supervision, gérer l'inventaire, traiter les alertes, gérer la collecte, les maintenances, "
         "produire les rapports, consulter l'audit, administrer). C'est la version Mermaid du diagramme "
         "dessiné à la main du chapitre 3.", False),
        ("01-use-cases/monitoring-use-cases.mmd", "Cas d'utilisation de la supervision",
         "Le zoom sur l'Opérateur NOC : collecte (SNMP, agent, collecte immédiate), règles, prise en "
         "charge, acquittement, résolution, maintenances.", True),
        ("01-use-cases/administration-use-cases.mmd", "Cas d'utilisation de l'administration",
         "Le zoom sur l'Administrateur : utilisateurs et rôles, périmètres par site, notifications, "
         "rapports planifiés, audit global, paramètres et conservation.", True),
    ]),
    ("Le domaine et la conception", [
        ("02-domain/domain-overview.mmd", "Modèle conceptuel du domaine",
         "Les objets du métier **sans aucune technique** (pas de JPA, pas de HTTP) : site, équipement, "
         "service supervisé, métrique, règle, alerte, notification, rapport, utilisateur, audit. Les "
         "multiplicités sont portées aux deux extrémités ; la seule **composition** est celle du service "
         "supervisé, qui n'existe pas sans son équipement. Les opérations sont des verbes métier "
         "(`prendreEnCharge`, `resoudre`), pas des accesseurs.", True),
        ("02-domain/design-model.mmd", "Modèle de conception : boundary, contrôle, entité, ports",
         "La traduction du domaine en conception : classes **frontière** (contrôleurs), **contrôle** "
         "(services applicatifs), **entités**, et **ports** que réalisent des adaptateurs (SNMP, agent, "
         "courriel). L'idée — le domaine ne connaît ni Spring ni SNMP — a été conservée : c'est elle qui "
         "explique les ports `MetricHistory`, `SnmpClient`, `HypervisorSource` ou `NotificationSender` "
         "du code actuel.", True),
    ]),
    ("Les séquences", [
        ("03-sequences/collection-and-alert.mmd", "Collecte puis évaluation des alertes",
         "Le scénario central : le planificateur déclenche la collecte (agent ou SNMP selon la "
         "configuration), les mesures sont validées et enregistrées, puis les règles sont évaluées ; "
         "une alerte est ouverte ou mise à jour, et la notification part si aucune maintenance n'est en "
         "cours. Les fragments `alt` et `opt` montrent les branches (échec de collecte, retour à la "
         "normale).", True),
        ("03-sequences/alert-handling.mmd", "Prise en charge, assignation et résolution",
         "Deux chemins vers le même résultat : un NOC **prend** l'alerte lui-même (verrou en base, "
         "conflit si quelqu'un l'a prise avant), ou un administrateur l'**assigne**. Chaque transition "
         "écrit un événement d'historique et une ligne d'audit.", True),
        ("03-sequences/token-refresh.mmd", "Connexion et renouvellement du jeton (ADR 0005)",
         "Jeton d'accès de 15 minutes gardé en mémoire par le navigateur, jeton de renouvellement dans "
         "un cookie `HttpOnly` ; chaque renouvellement **remplace** le jeton (rotation), et la "
         "réutilisation d'un ancien jeton révoque toute la famille de sessions : c'est la parade au vol "
         "de cookie. Le cours du chapitre 8 détaille le mécanisme.", True),
        ("03-sequences/collect-measure-and-open-alert.mmd", "Mesure, métrique, alerte notifiée (première version)",
         "Première version du scénario central, conservée pour la traçabilité : on y voit la "
         "déduplication (une seule alerte active par occurrence) avant l'existence des incidents.", False),
        ("03-sequences/acknowledge-and-resolve-alert.mmd", "Acquitter puis résoudre (première version)",
         "Où se trouvent l'autorisation, l'invariant de transition, la persistance et l'audit lors de "
         "l'acquittement puis de la résolution.", False),
    ]),
    ("Les activités et les états", [
        ("04-activities/metric-collection.mmd", "Activité : un cycle de collecte",
         "Le cycle planifié avec ses décisions : intervalle configurable par équipement, reprises en cas "
         "d'échec, alerte technique après épuisement des tentatives, maintenance qui coupe les "
         "notifications sans couper l'enregistrement, résolution automatique au retour à la normale.", True),
        ("04-activities/incident-lifecycle.mmd", "Activité : de la collecte à la clôture",
         "Le processus complet du point de vue de l'exploitation : collecte, validation, seuil, "
         "déduplication, notification, prise en charge, clôture.", True),
        ("05-states/alert-lifecycle.mmd", "États d'une alerte (jeu canonique)",
         "`OUVERTE` → `PRISE_EN_CHARGE` → `RESOLUE` → `ARCHIVEE`, avec la suppression logique. Dans le "
         "code, les états s'appellent `OPEN`, `IN_PROGRESS`, `RESOLVED` ; l'acquittement est devenu un "
         "événement d'historique plutôt qu'un état, ce qui évite une transition sans effet métier.", False),
        ("05-states/alert-state.mmd", "États d'une alerte (première version)",
         "La version initiale, avec un état `ACQUITTEE` séparé, abandonné ensuite pour la raison "
         "ci-dessus.", False),
    ]),
    ("Les composants, le déploiement et les paquets", [
        ("06-components/target-components.mmd", "Composants cibles",
         "Les blocs et leurs interfaces sans dépendance à Zabbix : interface web, API, collecte, alertes, "
         "notifications, base, agent, équipements SNMP, serveur de courriel.", False),
        ("06-components/components.mmd", "Composants (première version)",
         "La première décomposition, avec les protocoles majeurs sur les liens.", False),
        ("07-deployment/trans-dic1-target.mmd", "Déploiement cible",
         "Le serveur de supervision (Nginx, application, PostgreSQL), les agents sur les serveurs "
         "supervisés qui **poussent** leurs mesures en HTTPS, les équipements interrogés en SNMP, le "
         "serveur de courriel. C'est ce qui a été réalisé, enrichi depuis des récepteurs syslog, traps et "
         "NetFlow (chapitre 2).", False),
        ("10-packages/packages.mmd", "Paquets et dépendances",
         "Les paquets fonctionnels et techniques et le sens autorisé des dépendances. Ce diagramme est "
         "devenu exécutable : ses règles sont les tests ArchUnit qui font échouer la construction quand "
         "un module en appelle un autre sans en avoir le droit.", False),
    ]),
    ("Les données", [
        ("08-data/erd-target.mmd", "Modèle entité-association cible",
         "Les tables, clés et cardinalités minimales qui devaient porter les cas d'utilisation. Le "
         "schéma réel, construit par 65 migrations Flyway, en est une extension : mêmes tables "
         "centrales (`site`, `equipment`, `metric`, `alert_rule`, `alert`, `notification`, `app_user`, "
         "`audit_entry`), auxquelles se sont ajoutées incidents, astreinte, flux, événements, sécurité, "
         "page de statut.", True),
    ]),
    ("Les vues C4", [
        ("09-c4/context.mmd", "C4, niveau 1 : le contexte",
         "Qui utilise le système et avec quels systèmes il échange : personnes du CRI, équipements, "
         "serveurs avec agent, messagerie, annuaire, hyperviseur.", False),
        ("09-c4/containers.mmd", "C4, niveau 2 : les conteneurs",
         "Les unités déployées, celles de `docker-compose.prod.yml` : Nginx et l'interface, le serveur "
         "Spring Boot, PostgreSQL, la sauvegarde, et l'agent sur les machines supervisées.", True),
        ("09-c4/components.mmd", "C4, niveau 3 : les composants du serveur",
         "Les modules de `backend/src/main/java/sn/ept/transdic1` et leurs dépendances, telles que les "
         "contrôle ArchUnit.", True),
    ]),
]


def main():
    out = [INTRO]
    for titre, diagrammes in SECTIONS:
        out.append(f"\n## {titre}\n")
        for fichier, nom, commentaire, grand in diagrammes:
            code = (SRC / fichier).read_text(encoding="utf-8").strip()
            marque = "%% tall\n" if grand else ""
            if code.startswith("---"):
                fin = code.index("---", 3) + 3
                code = code[:fin] + "\n" + marque + code[fin:].lstrip("\n")
            else:
                code = marque + code
            out.append(f"\n### {nom}\n\n{commentaire} *(Fichier `{fichier}`.)*\n\n```mermaid\n{code}\n```\n")
    SORTIE.write_text("".join(out), encoding="utf-8", newline="\n")
    print("écrit", SORTIE)


if __name__ == "__main__":
    main()
