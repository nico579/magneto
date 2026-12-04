# magneto

*[English version](README.en.md)*

Un magnétophone pour Android, simple comme ceux d'autrefois : un gros bouton
rouge pour enregistrer, un bouton pour mettre en pause, et la liste des prises
en dessous. On touche une prise, elle se lit.

L'application ne demande rien d'autre que le micro, ne crée pas de compte et
n'envoie rien nulle part : même la transcription se fait sur le téléphone.
Elle ne se connecte que pour deux choses : vérifier au lancement si une
nouvelle version est publiée ici, et télécharger une fois le modèle de
transcription, si l'on s'en sert.

## Installer

Télécharger `magneto-android.apk` depuis la
[dernière release](https://github.com/nico579/magneto/releases/latest), puis
l'ouvrir sur le téléphone (Android 8 ou plus). Android demande la première fois
d'autoriser l'installation depuis le navigateur ou le gestionnaire de fichiers.

Ensuite, l'application se met à jour d'elle-même : au lancement, elle propose
la nouvelle version, la télécharge depuis GitHub, contrôle son empreinte
SHA-256 et sa signature, puis la confie à l'installateur d'Android. Les
enregistrements sont conservés.

## Ce qu'elle fait

- Enregistrer, mettre en pause, reprendre, arrêter. Tant que ça enregistre,
  l'écran reste allumé ; en pause, il se met en veille comme d'habitude. Si on
  l'éteint d'un appui sur le bouton du téléphone, ou qu'on passe à une autre
  application, la prise continue : une notification l'indique, avec sa durée
  et les boutons Pause et Arrêter.
- Un vumètre pour voir le niveau du micro, gradué en décibels comme celui d'un
  vrai magnétophone, et un chronomètre qui clignote en pause.
- Les prises sont nommées par leur date et leur heure (`2026-12-04 14.32.05`),
  ce qui les trie d'elles-mêmes ; on peut les renommer.
- Écouter une prise, avancer ou reculer dans la barre de lecture.
- Partager une prise (messagerie, courriel, Drive...) ou l'enregistrer ailleurs
  avec « Enregistrer sous… », supprimer.
- Transcrire une prise en texte, sur le téléphone même.

Le son est enregistré en AAC à 128 kbit/s, 44,1 kHz, mono, dans un fichier
`.m4a` que lit n'importe quel téléphone, PC ou Mac. Une heure de prise pèse
environ 58 Mo.

## La transcription

Le menu ⋮ d'une prise propose « Transcrire ». La parole y est reconnue par
[Whisper](https://github.com/openai/whisper), le modèle de reconnaissance
vocale d'OpenAI, que [whisper.cpp](https://github.com/ggml-org/whisper.cpp)
fait tourner sur le processeur du téléphone. Le son ne quitte pas le
téléphone, et la transcription marche en mode avion.

Il faut d'abord le modèle : 60 Mo (le modèle « base », quantifié), téléchargés
une seule fois depuis le dépôt de whisper.cpp sur Hugging Face. Le fichier est
épinglé à une révision précise du dépôt et contrôlé par son empreinte SHA-256
avant de servir. Le menu général permet de le supprimer pour rendre la place ;
il se télécharge de nouveau à la transcription suivante.

La transcription tourne en arrière-plan, écran éteint compris, avec une
notification qui montre l'avancement et permet d'annuler. On peut en lancer
plusieurs : elles attendent leur tour. Le texte est rangé à côté de la prise,
dans un fichier `.txt` du même nom qui la suit quand on la renomme ou la
supprime. « Voir la transcription » l'affiche, le copie ou le partage.

Whisper reçoit la langue du téléphone. Le son lui est donné par tranches
d'environ 5 minutes, pour tenir dans la mémoire d'un téléphone, et chaque
tranche se coupe dans une pause, pour ne pas trancher un mot en deux. Il faut
compter à peu près la moitié de la durée de la prise : sur un Moto G8 Power,
5 min 40 s de parole se transcrivent en moins de 3 minutes.

## Où sont les enregistrements

Dans le dossier privé de l'application, que les autres applications ne voient
pas. C'est un choix de simplicité : aucune permission de stockage à demander.
La contrepartie est importante : **désinstaller l'application efface les
enregistrements**. Pour garder une prise, la partager ou l'enregistrer
ailleurs avant.

## Construire

```
git clone --recursive https://github.com/nico579/magneto.git
cd magneto
./gradlew :app:testDebugUnitTest :app:assembleDebug
```

Il faut un JDK 17 ou plus (celui d'Android Studio convient) et le SDK Android.
whisper.cpp est un sous-module git, d'où `--recursive` (dans un clone qui
existe déjà : `git submodule update --init`) ; Gradle le compile avec le NDK
et CMake, qu'il installe lui-même s'ils manquent au SDK. L'APK de débogage s'appelle « magneto (essai) » et s'installe à côté de la
version publiée, sans la remplacer.

Chaque pull request passe par le workflow Android (tests, lint, APK). Une
release se publie en poussant un tag égal au fichier `VERSION`
(`git tag -a v0.1.0 -m "magneto 0.1.0" && git push origin v0.1.0`) : le
workflow Release signe l'APK de la clé du projet et le joint à la release.

## Licence

GPL v3, voir [LICENSE](LICENSE). whisper.cpp, compilé dans l'application, est
sous licence MIT, comme le modèle Whisper.
