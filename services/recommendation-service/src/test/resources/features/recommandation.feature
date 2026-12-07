# language: fr
Fonctionnalité: Recommandation de l'hôpital compétent le plus proche
  Pour acheminer une urgence au bon endroit
  En tant qu'intervenant d'urgence
  Je veux connaître l'hôpital le plus proche par la route qui offre la spécialité attendue et dispose d'un lit

  Scénario: une urgence cardiologique près de Fred Brooks est envoyée à Fred Brooks
    Étant donné les hôpitaux du jeu "scenario"
    Quand une urgence en "cardiology" est signalée près de l'hôpital "Hôpital Fred Brooks"
    Alors l'hôpital "Hôpital Fred Brooks" est recommandé
    Et la recommandation suit la distance routière

  Scénario: un hôpital sans lit disponible n'est pas recommandé même s'il est le plus proche
    Étant donné les hôpitaux du jeu "scenario"
    Quand une urgence en "cardiology" est signalée près de l'hôpital "Hôpital Julia Crusher"
    Alors l'hôpital "Hôpital Fred Brooks" est recommandé

  Scénario: la distance routière l'emporte sur la distance à vol d'oiseau
    Étant donné les hôpitaux du jeu "road-vs-crow"
    Quand une urgence en "neurosurgery" est signalée aux coordonnées "51.5040, 0.1160"
    Alors l'hôpital "Hôpital de Plumstead" est recommandé
    Et la recommandation suit la distance routière
    Et l'hôpital "Hôpital de Beckton" est plus proche à vol d'oiseau que l'hôpital recommandé
