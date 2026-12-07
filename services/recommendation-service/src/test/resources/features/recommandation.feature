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
    Et une demande de réservation de lit est publiée pour cette recommandation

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

  Scénario: à distance égale, le plus de lits l'emporte, puis l'ordre alphabétique
    Étant donné les hôpitaux du jeu "tie"
    Quand une urgence en "rheumatology" est signalée aux coordonnées "51.5400, -0.1400"
    Alors l'hôpital "Hôpital Babbage" est recommandé

  Scénario: aucun hôpital n'offre la spécialité
    Étant donné les hôpitaux du jeu "scenario"
    Quand une urgence en "vascular-surgery" est signalée aux coordonnées "51.4990, -0.1190"
    Alors la demande est refusée pour le motif "no-hospital-available"
    Et la raison donnée est "specialty-not-offered"

  Scénario: les hôpitaux qui offrent la spécialité n'ont aucun lit disponible
    Étant donné les hôpitaux du jeu "no-bed"
    Quand une urgence en "clinical-genetics" est signalée aux coordonnées "51.5000, -0.1000"
    Alors la demande est refusée pour le motif "no-hospital-available"
    Et la raison donnée est "no-bed-available"

  Scénario: une spécialité hors de la liste NHS est refusée
    Quand une urgence en "made-up-specialty" est signalée aux coordonnées "51.4990, -0.1190"
    Alors la demande est refusée pour le motif "unknown-specialty"

  Scénario: une urgence hors de la zone couverte est refusée
    Quand une urgence en "cardiology" est signalée aux coordonnées "48.8566, 2.3522"
    Alors la demande est refusée pour le motif "location-out-of-area"
