package ec.jat.archivos

import android.content.Context
import android.os.Environment
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Ajustes de la app. Regla JAT: todo tiene respaldo.
 * Cada cambio se copia también a Descargas/ArchivosJAT/respaldo_archivos_jat.json,
 * que sobrevive si se desinstala la app o se borran sus datos.
 */
object Datos {

    private fun prefs(c: Context) = c.getSharedPreferences("archivos_jat", Context.MODE_PRIVATE)

    fun carpetaRespaldo(): File =
        File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "ArchivosJAT")

    fun archivoRespaldo(): File = File(carpetaRespaldo(), "respaldo_archivos_jat.json")

    fun favoritos(c: Context): MutableList<String> {
        val out = mutableListOf<String>()
        try {
            val arr = JSONArray(prefs(c).getString("favoritos", "[]"))
            for (i in 0 until arr.length()) out.add(arr.getString(i))
        } catch (ex: Exception) { }
        return out
    }

    fun setFavoritos(c: Context, lista: List<String>) {
        prefs(c).edit().putString("favoritos", JSONArray(lista).toString()).putBoolean("inicializado", true).apply()
        guardarRespaldo(c)
    }

    fun letra(c: Context): Float = prefs(c).getFloat("letra", 1.15f)
    fun setLetra(c: Context, v: Float) {
        prefs(c).edit().putFloat("letra", v).putBoolean("inicializado", true).apply()
        guardarRespaldo(c)
    }

    /** 0 = nombre, 1 = fecha, 2 = tamaño, 3 = tipo */
    fun orden(c: Context): Int = prefs(c).getInt("orden", 0)
    fun setOrden(c: Context, v: Int) {
        prefs(c).edit().putInt("orden", v).putBoolean("inicializado", true).apply()
        guardarRespaldo(c)
    }

    fun ocultos(c: Context): Boolean = prefs(c).getBoolean("ocultos", false)
    fun setOcultos(c: Context, v: Boolean) {
        prefs(c).edit().putBoolean("ocultos", v).putBoolean("inicializado", true).apply()
        guardarRespaldo(c)
    }

    /** Clave de AcoustID para reconocer canciones por el sonido (la pega Jorge en la app; no va en el código). */
    fun claveAcoustid(c: Context): String = prefs(c).getString("acoustid", "")?.trim() ?: ""
    fun setClaveAcoustid(c: Context, v: String) {
        prefs(c).edit().putString("acoustid", v.trim()).putBoolean("inicializado", true).apply()
        guardarRespaldo(c)
    }

    // ---------- registro de canciones renombradas (respaldo para deshacer) ----------

    fun archivoRenombrados(): File = File(carpetaRespaldo(), "canciones_renombradas.json")

    private fun lotes(): JSONArray = try {
        val f = archivoRenombrados()
        if (f.exists()) JSONArray(f.readText()) else JSONArray()
    } catch (ex: Exception) { JSONArray() }

    private fun guardarLotes(a: JSONArray) {
        try {
            carpetaRespaldo().mkdirs()
            val tmp = File(carpetaRespaldo(), "canciones_renombradas.tmp")
            tmp.writeText(a.toString(1))
            if (!tmp.renameTo(archivoRenombrados())) {
                archivoRenombrados().writeText(a.toString(1))
                tmp.delete()
            }
        } catch (ex: Exception) { }
    }

    /** Guarda cada cambio de nombre (ruta vieja → ruta nueva) para poder deshacerlo. */
    fun registrarRenombrados(cambios: List<Pair<String, String>>) {
        if (cambios.isEmpty()) return
        val a = lotes()
        val lote = JSONObject()
        lote.put("fecha", System.currentTimeMillis())
        val arr = JSONArray()
        for ((de, aa) in cambios) arr.put(JSONObject().put("de", de).put("a", aa))
        lote.put("cambios", arr)
        a.put(lote)
        guardarLotes(a)
        try {
            File(carpetaRespaldo(), "canciones_renombradas.txt").appendText(
                "\n=== " + Tipos.fecha(System.currentTimeMillis()) + " ===\n" +
                    cambios.joinToString("\n") { (de, aa) -> File(de).name + "  →  " + File(aa).name + "   (" + (File(aa).parent ?: "") + ")" } + "\n"
            )
        } catch (ex: Exception) { }
    }

    /** Último grupo de canciones renombradas: (fecha, lista de cambios). */
    fun ultimoLote(): Pair<Long, List<Pair<String, String>>>? {
        val a = lotes()
        if (a.length() == 0) return null
        val o = a.getJSONObject(a.length() - 1)
        val arr = o.getJSONArray("cambios")
        val l = (0 until arr.length()).map { arr.getJSONObject(it).let { x -> x.getString("de") to x.getString("a") } }
        return o.optLong("fecha") to l
    }

    fun quitarUltimoLote() {
        val a = lotes()
        if (a.length() == 0) return
        a.remove(a.length() - 1)
        guardarLotes(a)
    }

    fun guardarRespaldo(c: Context) {
        try {
            val p = prefs(c)
            val o = JSONObject()
            o.put("app", "Archivos JAT")
            o.put("fecha", System.currentTimeMillis())
            o.put("favoritos", JSONArray(p.getString("favoritos", "[]")))
            o.put("letra", p.getFloat("letra", 1.15f).toDouble())
            o.put("orden", p.getInt("orden", 0))
            o.put("ocultos", p.getBoolean("ocultos", false))
            o.put("acoustid", p.getString("acoustid", "") ?: "")
            val dir = carpetaRespaldo()
            dir.mkdirs()
            val tmp = File(dir, "respaldo_archivos_jat.tmp")
            tmp.writeText(o.toString(2))
            val destino = archivoRespaldo()
            if (!tmp.renameTo(destino)) {
                destino.writeText(o.toString(2))
                tmp.delete()
            }
        } catch (ex: Exception) { }
    }

    /** Si la app es nueva (o se borraron sus datos) y existe un respaldo, lo recupera. */
    fun restaurarSiHaceFalta(c: Context): Boolean {
        val p = prefs(c)
        if (p.getBoolean("inicializado", false)) return false
        val f = archivoRespaldo()
        if (!f.exists()) {
            p.edit().putBoolean("inicializado", true).apply()
            return false
        }
        return try {
            val o = JSONObject(f.readText())
            p.edit()
                .putString("favoritos", o.optJSONArray("favoritos")?.toString() ?: "[]")
                .putFloat("letra", o.optDouble("letra", 1.15).toFloat())
                .putInt("orden", o.optInt("orden", 0))
                .putBoolean("ocultos", o.optBoolean("ocultos", false))
                .putString("acoustid", o.optString("acoustid", ""))
                .putBoolean("inicializado", true)
                .apply()
            true
        } catch (ex: Exception) {
            false
        }
    }
}
