# Travail restant

## Salon vocal et musique synchronisée (SPEC §7)

Seule fonctionnalité prévue qui n'est pas réalisée. L'écran « Salon vocal & musique » d'un groupe affiche pour
l'instant « Bientôt disponible ».

| Option | Contenu | Besoins | Complexité |
|---|---|---|---|
| A | Salon vocal + musique synchronisée | SDK Agora ou LiveKit, compte et App ID, jetons, permission micro, tests sur plusieurs appareils | Élevée, environ 2 à 3 jours |
| B | Musique synchronisée seulement | Gratuit : l'hôte choisit un morceau (URL audio), Firestore stocke `{trackUrl, startedAtServerTime, paused, positionMs}`, chaque téléphone calcule la position et appelle `seekTo` avec ExoPlayer, resynchronisation toutes les 10 s | Moyenne, environ 0,5 à 1 jour |
| C | Garder l'écran « Bientôt disponible » | Aucun | Aucune |

- [ ] Choisir une option
- [ ] La réaliser, si A ou B

Les autres améliorations possibles sont dans `docs/student_notes.md`, section 9.
