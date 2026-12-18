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


## Nouveau en 1.1.0 : mode « Pont USB »

Le mode Bluetooth ci-dessus reste disponible, mais sur une Switch à jour il peut être refusé (filtre Bluetooth,
voir « Limites connues »). Le mode **Pont USB** contourne ce problème : une petite carte **ESP32-S3** est branchée
en USB sur la Switch et se présente comme une **manette Pro filaire** (USB, identifiants 057E:2009). Le téléphone
envoie les boutons, les sticks et les mouvements à la carte par Wi-Fi. La carte crée son propre réseau Wi-Fi
« Joycon-Pont », donc aucune box internet n'est nécessaire. Comme la liaison avec la Switch est USB, ce mode ne
dépend ni de la version système de la Switch, ni du profil Bluetooth HID du téléphone. Il ne demande ni root,
ni Shizuku, ni modification de la Switch.

**Ce mode n'a pas encore été testé sur une vraie carte ni sur une vraie Switch.**

### Matériel

- Une carte **ESP32-S3 avec USB natif**, par exemple **Espressif ESP32-S3-DevKitC-1** (version N8R8 ou N16R8).
  Elle a deux prises USB-C : **USB** (native, utilisée vers la Switch) et **COM/UART** (utilisée pour installer le firmware).
  Au moins 4 Mo de flash. Une carte ESP32 « classique » ou une carte S3 dont la seule prise passe par une puce
  CH340/CP2102 ne convient pas.
- Un câble USB-C **données** entre le PC et la prise COM pour l'installation.
- Sur le dock : un câble USB-A mâle → USB-C (ou la carte branchée via un adaptateur) sur un port USB du dock.
  En mode portable : un adaptateur **USB-C mâle → USB-A femelle (OTG)**, plus le câble vers la prise USB de la carte.
- Sur la Switch : Paramètres de la console → **Manettes et capteurs** → **Communication filaire de la manette Pro** activée.

### Installer le firmware

Voir firmware/flash/index.html et la page de flash indiquée dans la release. Le fichier
Joycon-Pont-USB-ESP32S3.bin s'écrit à l'adresse 0x0. Compilation : pio run dans firmware/pont-usb
(PlatformIO, carte esp32-s3-devkitc-1, USB TinyUSB OTG grâce à ARDUINO_USB_MODE=0).

### Protocole réseau

Paquet UDP (port 4242) ou POST HTTP /in, petit-boutiste : J C, version 1, drapeaux (bit 0 = mouvements présents),
boutons uint32, sticks lx ly rx ry int16 (-32767..32767, y vers le haut), puis si mouvements ax ay az int16 (mg) et
gx gy gz int16 (0,1 °/s). Réponse J S, version, USB branché, manette initialisée. Sans paquet pendant 1 s, le pont
relâche tout. Page de secours : http://192.168.4.1 (boutons et sticks, sans mouvements).

### Origine du firmware

Code du pont écrit pour ce projet. Le comportement USB de la manette Pro filaire a été étudié à partir de
[GP2040-CE](https://github.com/OpenStickCommunity/GP2040-CE) (MIT) et de la documentation dekuNukem, sans copie de code.
Les projets [touchgadget/usbnswa](https://github.com/touchgadget/usbnswa),
[controllercustom/tgpadns](https://github.com/controllercustom/tgpadns) et
[david-bowiegxw/omni-webpad](https://github.com/david-bowiegxw/omni-webpad) (MIT) ont été consultés pour l'idée
« page web / réseau → manette USB » ; aucun de leur code n'est repris. [d0vere/SwitchNet](https://github.com/d0vere/SwitchNet)
(AGPL-3.0) a seulement été regardé pour ses fonctionnalités, aucun code repris. La page de flash utilise
ESP Web Tools (Apache-2.0), chargé depuis unpkg.

## Nouveau en 1.2.0 : association Bluetooth directe

Sur l'écran de manette du mode Bluetooth, le bouton **Associer à la Switch** :
1. vérifie que le profil HID est enregistré (et l'enregistre sinon) ;
2. demande de rendre le téléphone visible si besoin ;
3. si une Switch (« Nintendo Switch ») est déjà associée, tente BluetoothHidDevice.connect ;
4. sinon cherche la Switch (autorisation BLUETOOTH_SCAN), lance createBond, puis connect une fois associée.

Le journal, visible sur l'écran de manette, note la demande d'association (ACTION_PAIRING_REQUEST et son type),
chaque changement d'association, la raison d'échec quand Android la fournit (EXTRA_REASON / EXTRA_UNBOND_REASON,
valeurs cachées lues par leur nom), les appareils trouvés avec leur classe, et la classe Bluetooth du téléphone
quand le système la laisse lire.

Astuce documentée par JoyCon Droid : quand la demande d'association apparaît, ne pas appuyer tout de suite,
quitter « Changer le style/l'ordre » sur la Switch, puis appuyer sur « Associer ».

Cela ne contourne pas le filtre de classe Bluetooth de la Switch (système 12.0.0 et plus, classe attendue 0x002508).
Aucune méthode documentée et sans root n'a été trouvée pour changer la classe d'un téléphone. Les contournements
connus pour un téléphone non rooté passent par un autre appareil rooté ou un ordinateur Linux, donc par un intermédiaire.
