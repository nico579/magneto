package io.github.nico579.magneto

import androidx.core.content.FileProvider

/** Le FileProvider de la mise à jour, comme FournisseurMaj de hike2gpx : il ne partage que cache/maj. */
class FournisseurMaj : FileProvider()

/** Le FileProvider du partage : il ne confie que les enregistrements, à l'application choisie. */
class FournisseurEnregistrements : FileProvider()
