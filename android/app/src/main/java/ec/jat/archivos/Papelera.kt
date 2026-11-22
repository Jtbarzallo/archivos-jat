package ec.jat.archivos

import android.os.Environment
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Papelera JAT: lo borrado se mueve a la carpeta "PapeleraJAT" de la memoria interna.
 * El índice (indice.json) vive dentro de esa misma carpeta, así que sobrevive
 * aunque se desinstale la app. Se vacía sola después de 30 días.
 */
object Papelera {

    class Item(val guardado: String, val original: String, val fecha: Long, val tamano: Long) {
        fun archivo(): File = File(carpeta(), guardado)
        fun nombre(): String = File(original).name
    }

    fun carpeta(): File = File(Environment.getExternalStorageDirectory(), "PapeleraJAT")
    private fun indice(): File = File(carpeta(), "indice.json")

    @Synchronized
    fun leer(): MutableList<Item> {
        val out = mutableListOf<Item>()
        try {
            val f = indice()
            if (!f.exists()) return out
            val arr = JSONArray(f.readText())
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                out.add(Item(o.getString("guardado"), o.getString("original"), o.optLong("fecha"), o.optLong("tamano")))
            }
        } catch (ex: Exception) { }
        return out
    }

    @Synchronized
    private fun guardar(items: List<Item>) {
        val arr = JSONArray()
        for (it in items) {
            arr.put(JSONObject().put("guardado", it.guardado).put("original", it.original)
                .put("fecha", it.fecha).put("tamano", it.tamano))
        }
        val dir = carpeta()
        dir.mkdirs()
        val nomedia = File(dir, ".nomedia")
        if (!nomedia.exists()) {
            try { nomedia.createNewFile() } catch (ex: Exception) { }
        }
        indice().writeText(arr.toString(1))
    }

    fun estaDentro(f: File): Boolean = Operaciones.dentroDe(f, carpeta())

    /** Mueve un archivo o carpeta a la papelera. */
    @Synchronized
    fun enviar(f: File, cancelado: () -> Boolean) {
        val dir = carpeta()
        dir.mkdirs()
        val tam = Operaciones.tamano(f)
        val guardado = "${System.currentTimeMillis()}_${f.name}"
        var destino = File(dir, guardado)
        if (destino.exists()) destino = Operaciones.nombreLibre(dir, guardado)
        Operaciones.moverA(f, destino, {}, cancelado)
        val items = leer()
        items.add(Item(destino.name, f.absolutePath, System.currentTimeMillis(), tam))
        guardar(items)
    }

    @Synchronized
    fun restaurar(item: Item, cancelado: () -> Boolean): File {
        val original = File(item.original)
        val padre = original.parentFile ?: Environment.getExternalStorageDirectory()
        padre.mkdirs()
        val destino = if (original.exists()) Operaciones.nombreLibre(padre, original.name) else original
        val origen = item.archivo()
        if (origen.exists()) Operaciones.moverA(origen, destino, {}, cancelado)
        guardar(leer().filter { it.guardado != item.guardado })
        return destino
    }

    @Synchronized
    fun borrar(item: Item) {
        item.archivo().deleteRecursively()
        guardar(leer().filter { it.guardado != item.guardado })
    }

    @Synchronized
    fun vaciar() {
        for (it in leer()) it.archivo().deleteRecursively()
        guardar(emptyList())
    }

    /** Quita lo que lleva más de [dias] en la papelera y limpia entradas huérfanas. */
    @Synchronized
    fun limpiarViejos(dias: Int) {
        try {
            if (!indice().exists()) return
            val limite = System.currentTimeMillis() - dias * 24L * 60 * 60 * 1000
            val quedan = mutableListOf<Item>()
            for (it in leer()) {
                when {
                    !it.archivo().exists() -> { }
                    it.fecha < limite -> it.archivo().deleteRecursively()
                    else -> quedan.add(it)
                }
            }
            guardar(quedan)
        } catch (ex: Exception) { }
    }
}
