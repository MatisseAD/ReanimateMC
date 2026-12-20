# Audit de ReanimateMC 1.2.14

La revue porte sur le code Java, les événements Paper, les commandes, les fichiers de données et de configuration, les neuf langues et la compilation Maven. La base du dépôt est `a7d2aba`. Les corrections de la version 1.2.14 s’appliquent à la version publiée 1.2.13.

## Résultats

La compilation propre avec Java 21 et Maven 3.9.11 a produit `target/ReanimateMC-1.2.14.jar`. Les 47 tests sont passés sans échec, erreur ni test ignoré. Les 30 scénarios MockBukkit de cette suite ont aussi été rejoués avec le JAR assemblé, après retrait de VaultAPI et de PlaceholderAPI du chemin de classes. Le contrôle de l’archive confirme la version de `plugin.yml`, la présence des neuf langues et l’absence de classes de test ou de bibliothèques externes.

| Priorité | Risque observé | Correction et contrôle |
|---|---|---|
| Haute | Une reconnexion pouvait fausser le compte à rebours. Une ancienne tâche pouvait affecter un nouveau K.O. | L’échéance absolue persiste. Les tâches vérifient la session concernée. Les tests couvrent la reconnexion, l’expiration unique et deux K.O. successifs. |
| Haute | Des objets pouvaient changer pendant le soin ou manquer au moment du paiement. | Le plugin vérifie la main ou le coût cumulé au début et à la fin. Les tests couvrent le retrait, les doublons, les quantités invalides et la consommation à la réussite. |
| Haute | Une invocation de groupe pouvait attribuer un PNJ au mauvais joueur ou facturer des échecs. | Chaque bénéficiaire distinct devient propriétaire. Le plugin vérifie le fournisseur économique et retire le PNJ provisoire en cas de refus. Les tests couvrent le refus de paiement, les doublons et les événements annulés. |
| Haute | Perte de PNJ hors ligne et écrasement de fichiers illisibles. | Les sauvegardes utilisent un fichier temporaire. Les tests couvrent deux redémarrages, la santé, les entrées permanentes et les fichiers invalides. |
| Haute | Un clic hors du menu ou une action après retrait d’une permission pouvait être traité à tort. | Le menu identifie son inventaire et contrôle les emplacements. Le pillage vérifie la permission, la distance et l’état du joueur à chaque interaction. |
| Moyenne | Une seule attaque pouvait déclencher une exécution différée. | Une exécution normale exige des attaques répétées avec contrôle de la distance, de la visibilité et de la session. |
| Moyenne | Effets persistants, marqueurs orphelins et cibles de monstres obsolètes. | Nettoyage commun à la mort, au départ, à la réanimation et à l’arrêt. Les marqueurs du plugin sont identifiés. Le ciblage des monstres proches est réinitialisé à l’entrée en K.O. |
| Moyenne | Menu incohérent après rechargement, options superposées et messages manquants. | Le menu lit la configuration active. Les tests vérifient les clés et paramètres des messages, ainsi que le descripteur généré. |
| Moyenne | Le contrôle des mises à jour comparait la mauvaise version. Le workflow tentait de récupérer un artefact absent. | Comparaison numérique de la version du plugin, retour sur le fil serveur pour les notifications et envoi du JAR après vérification Maven. |

## Choix de jeu à vérifier avant la mise à jour

- **Opérateurs** — La permission `reanimatemc.bypass` est effective. Un opérateur meurt normalement en cas de dommage mortel. La commande `/rmc knockout <joueur>` permet de forcer un K.O. L’annulation de `PlayerKOEvent` laisse les dégâts initiaux suivre leur cours.
- **Déconnexion** — Le temps continue à s’écouler hors ligne et pendant un arrêt du serveur. Un joueur qui revient après l’échéance meurt une seule fois.
- **Soins manuels** — `reanimation.cooldown` concerne le bénéficiaire et `reanimation.revive_cooldown` le secouriste. Les deux valeurs sont de 60 secondes par défaut. Zéro désactive le délai correspondant.
- **Exécution** — La durée par défaut est de 40 ticks. Il faut rester à quatre blocs au maximum, en vue de la cible, avec au plus 15 ticks entre les coups.
- **Pillage** — `looting.enabled` est activé dans la configuration fournie. Seuls les détenteurs de `reanimatemc.loot` (opérateurs par défaut) peuvent ouvrir l’inventaire d’un joueur K.O. par clic droit, debout et main principale vide. Désactiver l’option pour interdire cet accès.
- **Économie** — `/rmc extend` coûte par défaut 100 unités par minute, au prorata des secondes. Un prix positif exige Vault et un fournisseur actif, sauf dérogation. Régler `npc_summon.extend_cost_per_minute` à zéro pour la gratuité. Une invocation de groupe peut réussir partiellement et utilise un seul délai de récupération.
- **Soigneur** — L’aide automatique suit l’équipe du propriétaire sur son tableau de scores. En l’absence d’équipe, elle inclut les joueurs proches. Pour convertir un golem, garder l’objet de conversion en main principale. L’objet supplémentaire exigé pour l’invocation peut être tenu dans l’autre main.
- **Fichiers existants** — Les listes et messages personnalisés gardent leurs valeurs. Comparer les alias de `knockout.allowed_commands` et les messages du dossier `lang/` à ceux fournis. En cas d’erreur de lecture d’un fichier de données, les écritures sur ce fichier sont suspendues. Le sauvegarder, corriger l’erreur signalée dans la console puis redémarrer.

## Portée de la validation

La compilation de la version 1.2.14 a réussi avec `mvn -B -ntp -U -C clean verify` sous JDK 21. Les dépôts Maven ont fourni Paper API 1.21.4, VaultAPI 1.7 et PlaceholderAPI 2.11.6. Ces bibliothèques restent externes au JAR. Le projet exclut l’ancienne API Bukkit 1.13 demandée par VaultAPI pour utiliser celle de Paper.

MockBukkit simule le serveur. Les tests remplacent notamment certaines opérations de navigation, de visibilité, de rendu des particules et de paiement par des doublures. Les essais avec fichiers volontairement invalides produisent des avertissements et une erreur de lecture attendue dans le journal. Les interactions avec de vrais clients et les performances sous charge restent à valider.

## Recette sur un serveur de préproduction

1. Sauvegarder le JAR en service et le dossier `plugins/ReanimateMC/`. Faire une compilation avec les dépôts usuels. Installer un seul JAR sur Paper 1.21.4 et Java 21. Vérifier `/rmc version` et `/rmc info` avec et sans intégrations.
2. Connecter deux joueurs sans privilèges et un administrateur. Provoquer des dégâts mortels avec et sans totem. Tester le soin manuel, son interruption, `/sr`, le signal de détresse, la reddition et l’exécution. Contrôler les objets, la santé, le décompte et les effets.
3. Déconnecter un joueur K.O. avant puis après l’échéance. Redémarrer avec des PNJ actifs et des propriétaires hors ligne. Vérifier l’absence de doublons, les points de vie, le temps restant, les changements de monde et le déchargement des chunks.
4. Essayer les trois types de PNJ avec et sans équipe. Vérifier leurs trajets, les particules, la protection des alliés et les débits réels avec Vault, y compris un refus de paiement. Vérifier les valeurs de PlaceholderAPI après une réanimation et une expiration.
5. Contrôler l’accès au menu et au pillage avant et après retrait des permissions. Refaire les gestes de reddition et de détresse sur Bedrock via Geyser si le serveur l’utilise. Comparer les temps de tick sous la charge habituelle.
6. Si un contrôle échoue, arrêter le serveur de test et restaurer ensemble le JAR précédent et sa sauvegarde de données.
