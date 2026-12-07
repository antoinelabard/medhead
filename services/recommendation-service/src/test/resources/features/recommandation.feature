# language: fr
Fonctionnalité: Recommandation de l'hôpital compétent le plus proche
  Pour acheminer une urgence au bon endroit
  En tant qu'intervenant d'urgence
  Je veux connaître l'hôpital le plus proche qui offre la spécialité attendue et dispose d'un lit

  Contexte:
    Étant donné les hôpitaux du jeu "scenario"

  Scénario: une urgence cardiologique près de Fred Brooks est envoyée à Fred Brooks
    Quand une urgence en "cardiology" est signalée près de l'hôpital "Hôpital Fred Brooks"
    Alors l'hôpital "Hôpital Fred Brooks" est recommandé
    Et la recommandation est estimée à vol d'oiseau

  Scénario: un hôpital sans lit disponible n'est pas recommandé même s'il est le plus proche
    Quand une urgence en "cardiology" est signalée près de l'hôpital "Hôpital Julia Crusher"
    Alors l'hôpital "Hôpital Fred Brooks" est recommandé
