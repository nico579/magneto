# magneto

*[English version](README.en.md)*

Un magnétophone pour Android, simple comme ceux d'autrefois : un gros bouton
rouge pour enregistrer, un bouton pour mettre en pause, et la liste des prises
en dessous. On touche une prise, elle se lit.

L'application ne demande rien d'autre que le micro, ne crée pas de compte et
n'envoie rien nulle part. Sa seule connexion est celle qui vérifie, au
lancement, si une nouvelle version est publiée ici.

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

- Enregistrer, mettre en pause, reprendre, arrêter. La prise continue écran
  éteint ou dans une autre application : une notification l'indique, avec sa
  durée et les boutons Pause et Arrêter.
- Un vumètre pour voir le niveau du micro, gradué en décibels comme celui d'un
  vrai magnétophone, et un chronomètre qui clignote en pause.
- Les prises sont nommées par leur date et leur heure (`2026-12-04 14.32.05`),
  ce qui les trie d'elles-mêmes ; on peut les renommer.
- Écouter une prise, avancer ou reculer dans la barre de lecture.
- Partager une prise (messagerie, courriel, Drive...) ou l'enregistrer ailleurs
  avec « Enregistrer sous… », supprimer.

Le son est enregistré en AAC à 128 kbit/s, 44,1 kHz, mono, dans un fichier
`.m4a` que lit n'importe quel téléphone, PC ou Mac. Une heure de prise pèse
environ 58 Mo.

## Où sont les enregistrements

Dans le dossier privé de l'application, que les autres applications ne voient
pas. C'est un choix de simplicité : aucune permission de stockage à demander.
La contrepartie est importante : **désinstaller l'application efface les
enregistrements**. Pour garder une prise, la partager ou l'enregistrer
ailleurs avant.

## Construire

```
./gradlew :app:testDebugUnitTest :app:assembleDebug
```

Il faut un JDK 17 ou plus (celui d'Android Studio convient) et le SDK Android.
L'APK de débogage s'appelle « magneto (essai) » et s'installe à côté de la
version publiée, sans la remplacer.

Chaque pull request passe par le workflow Android (tests, lint, APK). Une
release se publie en poussant un tag égal au fichier `VERSION`
(`git tag -a v0.1.0 -m "magneto 0.1.0" && git push origin v0.1.0`) : le
workflow Release signe l'APK de la clé du projet et le joint à la release.

## Licence

GPL v3, voir [LICENSE](LICENSE).
