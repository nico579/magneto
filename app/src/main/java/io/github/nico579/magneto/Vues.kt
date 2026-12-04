package io.github.nico579.magneto

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View
import kotlin.math.max
import kotlin.math.min

/**
 * Un bouton rond dessiné, sans image à charger, comme BoutonRond de hike2gpx.
 * ENREGISTRER : rouge, un disque blanc au repos, un carré blanc pendant la prise.
 * PAUSE et LECTURE : gris, deux barres quand ça tourne, un triangle sinon.
 */
class BoutonRond(context: Context, private val genre: Genre) : View(context) {
    enum class Genre { ENREGISTRER, PAUSE, LECTURE }

    /** Vrai quand la prise ou la lecture tourne. */
    var actif = false
        set(v) {
            field = v
            invalidate()
        }

    private val densite = context.resources.displayMetrics.density
    private val fond = Paint(Paint.ANTI_ALIAS_FLAG)
    private val plein = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xffffffff.toInt() }
    private val forme = Path()
    private val rect = RectF()

    init {
        isClickable = true
        isFocusable = true
    }

    override fun drawableStateChanged() {
        super.drawableStateChanged()
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val rayon = min(width, height) / 2f - 2 * densite
        fond.color = when {
            !isEnabled -> 0xff424242.toInt()
            genre == Genre.ENREGISTRER -> if (isPressed) 0xffb71c1c.toInt() else 0xffe53935.toInt()
            else -> if (isPressed) 0xff263238.toInt() else 0xff455a64.toInt()
        }
        canvas.drawCircle(cx, cy, rayon, fond)
        val r = rayon * 0.42f
        when {
            genre == Genre.ENREGISTRER && !actif -> canvas.drawCircle(cx, cy, r, plein)
            genre == Genre.ENREGISTRER -> {
                rect.set(cx - r * 0.8f, cy - r * 0.8f, cx + r * 0.8f, cy + r * 0.8f)
                canvas.drawRoundRect(rect, 3 * densite, 3 * densite, plein)
            }
            actif -> {
                val l = r * 0.32f
                rect.set(cx - r * 0.75f, cy - r * 0.8f, cx - r * 0.75f + l * 2, cy + r * 0.8f)
                canvas.drawRect(rect, plein)
                rect.offset(r * 1.5f - l * 2, 0f)
                canvas.drawRect(rect, plein)
            }
            else -> {
                forme.reset()
                forme.moveTo(cx - r * 0.55f, cy - r * 0.85f)
                forme.lineTo(cx + r * 0.9f, cy)
                forme.lineTo(cx - r * 0.55f, cy + r * 0.85f)
                forme.close()
                canvas.drawPath(forme, plein)
            }
        }
    }
}

/**
 * Le vumètre : une barre qui monte avec le niveau du micro, verte, puis
 * orange, puis rouge près de la saturation. Elle retombe doucement, comme
 * l'aiguille d'un vrai magnétophone, et garde la crête un instant.
 */
class Vumetre(context: Context) : View(context) {
    private val densite = context.resources.displayMetrics.density
    private val piste = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xff2a2a2a.toInt() }
    private val barre = Paint(Paint.ANTI_ALIAS_FLAG)
    private val repere = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xffffffff.toInt() }
    private val rect = RectF()
    private var affiche = 0f
    private var crete = 0f
    private var creteDepuis = 0

    /** Le niveau mesuré, de 0 à 1 (Enregistrements.niveau). */
    fun mesurer(niveau: Float) {
        affiche = max(niveau, affiche * 0.85f)
        if (niveau >= crete) {
            crete = niveau
            creteDepuis = 0
        } else if (++creteDepuis > 20) crete = max(affiche, crete * 0.95f)
        invalidate()
    }

    fun vider() {
        affiche = 0f
        crete = 0f
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val arrondi = height / 2f
        rect.set(0f, 0f, width.toFloat(), height.toFloat())
        canvas.drawRoundRect(rect, arrondi, arrondi, piste)
        if (affiche > 0f) {
            barre.color = when {
                affiche > 0.9f -> 0xffe53935.toInt()
                affiche > 0.75f -> 0xffffa000.toInt()
                else -> 0xff43a047.toInt()
            }
            rect.set(0f, 0f, max(height.toFloat(), width * affiche), height.toFloat())
            canvas.drawRoundRect(rect, arrondi, arrondi, barre)
        }
        if (crete > 0.02f) {
            val x = (width - 2 * densite) * crete
            canvas.drawRect(x, 0f, x + 2 * densite, height.toFloat(), repere)
        }
    }
}
