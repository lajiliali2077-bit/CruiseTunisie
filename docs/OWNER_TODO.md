# OWNER_TODO — actions pour toi (le propriétaire)

Coche `[x]` quand c'est fait. Les nouveaux éléments sont ajoutés en haut.

- [ ] 2026-12-17 | PRIORITÉ moyenne | Choix : salon vocal + musique synchronisée (SPEC §7)
  Pourquoi : cette fonctionnalité demande ton accord (et peut-être un compte externe). | Étapes pour toi : 1) Lis les 3 options ci-dessous 2) Coche UNE option en remplaçant `( )` par `(x)` 3) Coche cet élément.
  - ( ) A) Salon vocal (SDK Agora ou LiveKit : compte + App ID nécessaires) + musique synchronisée. Complexité : élevée (~2–3 jours ; SDK natif, jetons, permissions micro, tests à plusieurs appareils).
  - ( ) B) Musique synchronisée seulement, gratuite : l'hôte choisit un morceau (URL audio), Firestore stocke `{trackUrl, startedAtServerTime, paused, positionMs}`, chaque téléphone calcule la position et fait `seekTo` avec ExoPlayer, resynchronisation toutes les 10 s. Complexité : moyenne (~0,5–1 jour).
  - ( ) C) Rien (l'écran « Bientôt disponible » reste).
  Ce que j'ai fait en attendant : écran « Salon vocal & musique » avec le texte « Bientôt disponible ».
  Quand c'est fait : coche [x]
