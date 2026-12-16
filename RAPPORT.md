# TP SAT Planning — PDDL4J

**Étudiants :** Alex Marchetto & Alexis Rebelo
**Dépôt :** https://github.com/AlexMarchetto/sat-ai-planning

---

## Exercice 1 : Planificateur SAT

### Implémentation

Le planificateur est dans [src/fr/uga/pddl4j/examples/sat/](src/fr/uga/pddl4j/examples/sat/).

**Encodage** ([SATEncoding.java](src/fr/uga/pddl4j/examples/sat/SATEncoding.java)), pour un horizon de `n` étapes :

- **Variables :** une variable par fluent `f` à chaque étape `t ∈ [0, n]` et une variable par action `a` à chaque étape `t ∈ [0, n-1]`.
- **État initial :** `f_0` pour chaque fluent de l'état initial, `¬f_0` pour tous les autres (monde clos).
- **But :** `f_n` (resp. `¬f_n`) pour chaque fluent positif (resp. négatif) du but.
- **Actions :** `a_t → pre(a)_t ∧ eff⁺(a)_{t+1} ∧ ¬eff⁻(a)_{t+1}`, soit une clause `(¬a_t ∨ l)` par littéral.
- **Axiomes de cadre explicatifs :**
  `(f_t ∨ ¬f_{t+1} ∨ ⋁ a_t | f ∈ eff⁺(a))` et `(¬f_t ∨ f_{t+1} ∨ ⋁ a_t | f ∈ eff⁻(a))`.
- **Exclusion des actions :** `(¬a_t ∨ ¬b_t)` pour toute paire d'actions à chaque étape (au plus une action par étape).

**Résolution** ([SAT.java](src/fr/uga/pddl4j/examples/sat/SAT.java)) : on encode avec `n = 1`, puis on double `n` tant que la formule est insatisfiable (et que le temps limite n'est pas atteint).

**Décodage :** les actions dont la variable est vraie dans le modèle sont ajoutées au plan dans l'ordre des étapes (les étapes vides sont ignorées).

**Validation :** chaque plan trouvé est vérifié avec VAL. Tous les plans produits sur les benchmarks sont **valides**.

### Script de comparaison

[benchmark.py](benchmark.py) (Python 3 + matplotlib) lance le planificateur SAT et HSP (A* de PDDL4J) sur les 4 domaines, enregistre le temps total et la longueur du plan dans [results/results.csv](results/results.csv), puis trace les 8 figures. Les problèmes sont ordonnés en abscisse par temps de résolution croissant de HSP.

Commande utilisée : `python3 benchmark.py -t 60` (temps limite de 60 s par exécution).

### Résultats

| Domaine | Problèmes | Résolus HSP | Résolus SAT |
|---|---|---|---|
| blocksworld | 13 | 13 | 13 |
| depots | 5 | 4 | 2 |
| gripper | 5 | 5 | 2 |
| logistics | 5 | 5 | 5 |

#### Blocksworld

![blocksworld temps total](results/figures/blocksworld_runtime.png)
![blocksworld longueur du plan](results/figures/blocksworld_makespan.png)

#### Depots

![depots temps total](results/figures/depots_runtime.png)
![depots longueur du plan](results/figures/depots_makespan.png)

#### Gripper

![gripper temps total](results/figures/gripper_runtime.png)
![gripper longueur du plan](results/figures/gripper_makespan.png)

#### Logistics

![logistics temps total](results/figures/logistics_runtime.png)
![logistics longueur du plan](results/figures/logistics_makespan.png)

### Quel est le meilleur ?

**HSP est meilleur sur les deux métriques et sur les quatre domaines.**

- **Temps total :** HSP est plus rapide sur tous les problèmes (de ×1,7 à ×180 ; ex. gripper p02 : 0,16 s contre 29,1 s). HSP résout aussi plus de problèmes (27/28 contre 22/28) : le planificateur SAT dépasse le temps limite dès les problèmes moyens de depots et gripper. La taille de la formule croît avec l'horizon, et les clauses d'exclusion mutuelle sont en O(n·|A|²).
- **Longueur du plan :** les plans de HSP sont toujours plus courts ou égaux (ex. logistics p05 : 17 contre 32). Le doublement de l'horizon (1, 2, 4, 8, 16, 32…) fait que la formule est satisfaite pour un horizon pouvant aller jusqu'à deux fois la longueur minimale, et le solveur SAT n'a aucune raison de choisir le plan le plus court dans cette borne.

---

## Exercice 2 : Encodage SAT

**Question :** une formule 3SAT aléatoire encodée en problème de planification, puis réencodée en SAT par le planificateur, sera-t-elle plus difficile, plus facile, ou de difficulté équivalente ?

**Réponse : elle sera plus difficile (ou au mieux équivalente), jamais plus facile.**

- **Elle ne peut pas être plus facile.** La formule produite par le planificateur est satisfiable si et seulement si la formule d'origine l'est : la difficulté intrinsèque de l'instance d'origine est conservée. L'encodage n'ajoute aucune information qui aiderait à trouver une affectation.
- **Elle est en pratique plus difficile.** L'encodage multiplie les variables (chaque fluent et chaque action dupliqués à chaque étape) et les clauses (actions, axiomes de cadre, exclusions mutuelles en O(n·|A|²)). Une grande partie de ces variables est déterminée par propagation unitaire, mais le solveur doit tout de même les traiter. De plus, le planificateur résout une suite de formules (horizons 1, 2, 4…) avant d'atteindre un horizon suffisant.
- **Effet sur la transition de phase.** La formule encodée est structurée, pas aléatoire : son propre ratio clauses/variables n'a pas de sens vis-à-vis du seuil 4,27. La difficulté reste gouvernée par le ratio `r` de la formule d'origine : le profil « facile-difficile-facile » est conservé, avec un pic toujours autour de `r ≈ 4,27`. En revanche, le coût de l'encodage s'ajoute partout, ce qui rend même les instances « faciles » (r faible ou r élevé) plus coûteuses que l'instance d'origine. Pour r élevé, la formule d'origine est insatisfiable : le planificateur doit alors prouver l'absence de plan pour chaque horizon, ce qui est bien plus coûteux que de réfuter directement la formule d'origine.
