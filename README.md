# Cours interactif — application Android

Lecteur des cours interactifs d'informatique (CPGE) : tableau noir, étapes, tirage au sort, chrono, télécommande de présentation.

## Récupérer l'application
Onglet **Releases** du dépôt → dernière version → `CoursInteractif.apk` → installer sur le téléphone
(autoriser « Installer des applications inconnues » pour le navigateur la première fois).

## Ajouter un cours
Déposer le fichier `.html` dans `app/src/main/assets/cours/`, l'ajouter à la liste `COURS` de
`app/src/main/assets/index.html`, puis enregistrer (commit) : GitHub reconstruit l'application tout seul.
Sans reconstruire : bouton « Ouvrir un fichier .html… » dans l'application, ou « Ouvrir avec » depuis le gestionnaire de fichiers.

L'assistant IA ne fonctionne que dans la page ouverte sur claude.ai.

## Télécommande (téléphone → PC projeté)
- **Wi-Fi** : lancer `TelecommandeCours.exe` (onglet Releases) sur le PC, puis dans l'appli : Télécommande › Wi-Fi › Chercher le PC.
- **Bluetooth** : Télécommande › Bluetooth › Activer le mode clavier, puis ajouter le téléphone dans les paramètres Bluetooth du PC (Android 9 minimum).
