COMPILER SANS RIEN INSTALLER (GitHub fait le travail dans le cloud, gratuit)

1. Cree un compte sur github.com (navigateur seulement).
2. New repository -> nom "stalkermod" -> Create.
3. "uploading an existing file" -> glisse TOUT le contenu du dossier stalkermod
   (src, build.gradle, gradle.properties, settings.gradle, .github).
   Si le dossier .github n'est pas pris : Add file > Create new file, nom
   ".github/workflows/build.yml", colle le contenu du fichier build.yml.
4. Onglet "Actions" -> attends ~5 min -> clique le build -> "Artifacts" -> stalkermod-jar.
5. Dezippe, mets le .jar dans mods (Forge 1.20.1) avec GeckoLib 4.8.6 (+ TaCZ).
Si le build echoue (croix rouge), copie-moi l'erreur du log.
