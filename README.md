# Joycon

Application Android (interface en français) qui fait passer le téléphone pour une manette
Nintendo Switch (**Joy-Con gauche**, **Joy-Con droit** ou **manette Pro**) en Bluetooth :
boutons à l'écran, sticks tactiles, croix directionnelle, et mouvements grâce au gyroscope et à
l'accéléromètre du téléphone.

- APK signée : voir les [Releases](../../releases)
- Android 9 (API 28) minimum : le profil Bluetooth « HID Device » n'existe qu'à partir d'Android 9
- Pas de root, pas de Shizuku, pas de débogage

## Signature des mises à jour (important)

Toutes les versions sont signées avec la **même clé** : `keystore/joycon-release.jks` (alias `joycon`),
utilisée par `app/build.gradle.kts` pour les builds `release` et `debug`, en local comme dans GitHub Actions.
**Cette clé ne doit jamais changer ni être perdue** : Android refuse d'installer une mise à jour signée avec une
autre clé (il faudrait désinstaller l'appli).
Empreinte SHA-256 du certificat : `9ceaf12ec1aaeff07fa000799ce964f73970dbb885b351c43e8c6e50abd892c0`.
Vérification : `apksigner verify --print-certs Joycon-x.y.z.apk`.

Nom des fichiers publiés : `Joycon-<version>.apk` (ex. `Joycon-1.0.0.apk`), tag `v<version>`.
La mise à jour intégrée cherche ce fichier dans la dernière release : garder ce nom.

## Mise à jour intégrée

Au lancement, et avec le bouton **Vérifier les mises à jour** (onglet « À propos », qui affiche la version
installée), l'appli interroge la dernière release GitHub via l'API publique, sans jeton. Si une version plus
récente existe, elle affiche « Mise à jour disponible (vX.Y.Z) », les notes de version et un bouton
**Mettre à jour** qui télécharge l'APK (avec progression) puis lance l'installation. Si besoin, elle guide
vers le réglage « Installer des applis inconnues ».

## Utilisation

1. Installe `Joycon-x.y.z.apk` et ouvre l'appli. Autorise « Appareils à proximité » (Bluetooth) si demandé.
2. L'accueil indique si le téléphone propose le profil Bluetooth **HID Device** (✔ ou ✖).
3. Active le Bluetooth. Éventuellement, dans « Nom Bluetooth », choisis « Pro Controller » : le nom d'origine
   est mémorisé et peut être restauré.
4. Touche **Joy-Con gauche**, **Manette Pro** ou **Joy-Con droit**. Accepte de rendre le téléphone visible.
   L'écran passe à l'horizontale et affiche la manette.
5. Sur la Switch : menu HOME → **Manettes** → **Changer le style/l'ordre**. Attends que la console détecte le
   téléphone ; si une demande d'association apparaît sur le téléphone, accepte-la.
6. Une fois « Connecté » affiché en haut de l'écran, quitte l'écran de la Switch et joue.
7. **‹ Menu** arrête l'émulation.

## Limites connues (à lire)

- **Filtre de la Switch depuis le système 12.0.0** : la console vérifie la *classe Bluetooth* de l'appareil qui
  demande à s'associer et n'accepte que les appareils déclarés comme périphérique/manette. Un téléphone se
  déclare comme téléphone, et une application normale ne peut pas changer cette classe (il faut la permission
  système `BLUETOOTH_PRIVILEGED`, donc root ou une appli système). L'application de référence JoyCon Droid
  exige d'ailleurs un téléphone rooté pour cette raison. **Sur une Switch à jour et non modifiée, la connexion
  peut donc être refusée par la console**, même si le téléphone gère le profil HID Device. Sur une Switch
  modifiée avec Mission Control (Atmosphère), ce filtre est contourné.
- **Profil HID Device désactivé** : certaines surcouches constructeur peuvent désactiver ce profil. L'accueil
  le teste au lancement et l'affiche.
- Pas de vibrations (rumble) renvoyées au téléphone, pas d'amiibo/NFC.
- Mouvements approximatifs : l'orientation des capteurs d'un Joy-Con diffère de celle d'une manette Pro.
- L'application n'a pas encore été testée sur un vrai téléphone ni sur une vraie Switch.

## Origine et licences

Code original. Le protocole des manettes Switch a été réimplémenté à partir de la documentation publique de
rétro-ingénierie [dekuNukem/Nintendo_Switch_Reverse_Engineering](https://github.com/dekuNukem/Nintendo_Switch_Reverse_Engineering).
Aucun code de JoyCon Droid ni de joycontrol (GPL-3.0) n'est repris. La mise à jour intégrée reprend le
fonctionnement de l'application Ampli Étalon du même auteur.

Nintendo, Nintendo Switch et Joy-Con sont des marques de Nintendo. Cette application n'est pas affiliée à Nintendo.
