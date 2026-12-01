package ec.jat.archivos

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.StatFs
import android.provider.Settings
import android.text.InputType
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.ArrayAdapter
import android.widget.BaseAdapter
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.FileProvider
import java.io.File
import kotlin.concurrent.thread

class MainActivity : Activity() {

    companion object {
        private const val FONDO = 0xFF0F1524.toInt()
        private const val TARJETA = 0xFF1C2540.toInt()
        private const val TARJETA_SEL = 0xFF3B4D86.toInt()
        private const val ACENTO = 0xFFFFC857.toInt()
        private const val TEXTO = 0xFFFFFFFF.toInt()
        private const val TENUE = 0xFFC9D2E6.toInt()
        private const val ROJO = 0xFFFF7B7B.toInt()
        private const val PEDIR_PERMISO = 10
        private const val TEMA_DIALOGO = android.R.style.Theme_Material_Dialog_Alert
    }

    // ---------- pantallas ----------

    private sealed class Vista {
        object Inicio : Vista()
        class Carpeta(val dir: File) : Vista()
        class Lista(val titulo: String, val conCarpeta: Boolean, val cargar: () -> List<File>) : Vista() {
            var resultado: List<File>? = null
        }
        object Papelera : Vista()
    }

    private class Fila(
        val file: File,
        val nombre: String,
        val detalle: String,
        val esCarpeta: Boolean,
        val item: ec.jat.archivos.Papelera.Item? = null
    )

    private val pila = ArrayList<Vista>()
    private val actual: Vista get() = pila.last()

    private var filas: List<Fila> = emptyList()
    private val seleccion = LinkedHashSet<File>()
    private var portapapeles: List<File> = emptyList()
    private var cortar = false
    private var letra = 1.15f
    private var carga = 0
    private var conPermiso = false
    private var tituloBase = "Archivos JAT"
    private val posiciones = HashMap<String, Int>()

    private lateinit var btnAtras: TextView
    private lateinit var titulo: TextView
    private lateinit var btnBuscar: TextView
    private lateinit var btnMenu: TextView
    private lateinit var ruta: TextView
    private lateinit var scrollInicio: ScrollView
    private lateinit var inicioCont: LinearLayout
    private lateinit var lista: ListView
    private lateinit var vacio: TextView
    private lateinit var cargando: ProgressBar
    private lateinit var barraSel: LinearLayout
    private lateinit var barraPegar: LinearLayout
    private val adaptador = Adaptador()

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun TextView.tam(sp: Float) = setTextSize(TypedValue.COMPLEX_UNIT_SP, sp * letra)

    // =====================================================================
    // Ciclo de vida
    // =====================================================================

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = FONDO
        window.navigationBarColor = FONDO
        conPermiso = tienePermiso()
        if (conPermiso) prepararConPermiso()
        letra = Datos.letra(this)
        pila.add(Vista.Inicio)
        construirPantalla()
        mostrar()
    }

    override fun onResume() {
        super.onResume()
        val ahora = tienePermiso()
        if (ahora != conPermiso) {
            conPermiso = ahora
            if (ahora) {
                prepararConPermiso()
                letra = Datos.letra(this)
                construirPantalla()
            }
            mostrar()
        } else if (conPermiso && seleccion.isEmpty()) {
            refrescar()
        }
    }

    private fun prepararConPermiso() {
        Datos.restaurarSiHaceFalta(this)
        thread { Papelera.limpiarViejos(30) }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (!volver()) {
            @Suppress("DEPRECATION")
            super.onBackPressed()
        }
    }

    /** Retrocede un paso. Devuelve false si ya está en el inicio. */
    private fun volver(): Boolean {
        if (seleccion.isNotEmpty()) {
            seleccion.clear()
            adaptador.notifyDataSetChanged()
            actualizarBarras()
            return true
        }
        if (pila.size > 1) {
            pila.removeAt(pila.lastIndex)
            mostrar()
            return true
        }
        return false
    }

    // =====================================================================
    // Permiso
    // =====================================================================

    private fun tienePermiso(): Boolean =
        if (Build.VERSION.SDK_INT >= 30) Environment.isExternalStorageManager()
        else checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED

    private fun pedirPermiso() {
        if (Build.VERSION.SDK_INT >= 30) {
            try {
                startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName")))
            } catch (ex: Exception) {
                try { startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) } catch (ex: Exception) { }
            }
        } else {
            requestPermissions(arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE), PEDIR_PERMISO)
        }
    }

    // =====================================================================
    // Construcción de la pantalla
    // =====================================================================

    private fun fondoRedondo(color: Int, radio: Int = 14): GradientDrawable =
        GradientDrawable().apply { setColor(color); cornerRadius = dp(radio).toFloat() }

    private fun botonIcono(texto: String, alTocar: (View) -> Unit): TextView = TextView(this).apply {
        text = texto
        setTextColor(TEXTO)
        tam(24f)
        gravity = Gravity.CENTER
        minWidth = dp(48)
        setPadding(dp(10), dp(6), dp(10), dp(6))
        val tv = TypedValue()
        theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, tv, true)
        setBackgroundResource(tv.resourceId)
        setOnClickListener { alTocar(it) }
    }

    private fun construirPantalla() {
        val raiz = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(FONDO)
        }

        val barra = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), dp(8), dp(4), dp(4))
        }
        btnAtras = botonIcono("←") { volver() }
        titulo = TextView(this).apply {
            setTextColor(TEXTO)
            tam(21f)
            typeface = Typeface.DEFAULT_BOLD
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(dp(6), 0, dp(4), 0)
        }
        btnBuscar = botonIcono("🔍") { pedirBusqueda() }
        btnMenu = botonIcono("⋮") { mostrarMenu() }
        barra.addView(btnAtras)
        barra.addView(titulo, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        barra.addView(btnBuscar)
        barra.addView(btnMenu)

        ruta = TextView(this).apply {
            setTextColor(ACENTO)
            tam(14f)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.START
            setPadding(dp(16), 0, dp(16), dp(8))
            setOnClickListener { saltarRuta() }
        }

        val contenedor = FrameLayout(this)
        scrollInicio = ScrollView(this)
        inicioCont = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(4), dp(12), dp(24))
        }
        scrollInicio.addView(inicioCont)

        lista = ListView(this).apply {
            divider = ColorDrawable(FONDO)
            dividerHeight = dp(6)
            setPadding(dp(10), dp(4), dp(10), dp(16))
            clipToPadding = false
            isFastScrollEnabled = true
            adapter = adaptador
            setOnItemClickListener { _, _, pos, _ -> tocarFila(pos) }
            setOnItemLongClickListener { _, _, pos, _ ->
                filas.getOrNull(pos)?.let { alternar(it.file) }
                true
            }
        }
        vacio = TextView(this).apply {
            setTextColor(TENUE)
            tam(18f)
            gravity = Gravity.CENTER
            setPadding(dp(24), dp(24), dp(24), dp(24))
        }
        cargando = ProgressBar(this)

        contenedor.addView(scrollInicio, FrameLayout.LayoutParams(-1, -1))
        contenedor.addView(lista, FrameLayout.LayoutParams(-1, -1))
        contenedor.addView(vacio, FrameLayout.LayoutParams(-1, -1))
        contenedor.addView(cargando, FrameLayout.LayoutParams(dp(56), dp(56), Gravity.CENTER))

        barraPegar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(10), dp(8), dp(10), dp(8))
            setBackgroundColor(TARJETA)
        }
        barraSel = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(4), dp(6), dp(4), dp(6))
            setBackgroundColor(TARJETA)
        }

        raiz.addView(barra)
        raiz.addView(ruta)
        raiz.addView(contenedor, LinearLayout.LayoutParams(-1, 0, 1f))
        raiz.addView(barraPegar)
        raiz.addView(barraSel)
        Firma.poner(this, raiz, FONDO, TEXTO)
    }

    // =====================================================================
    // Mostrar cada pantalla
    // =====================================================================

    private fun clave(v: Vista): String = when (v) {
        is Vista.Inicio -> "inicio"
        is Vista.Carpeta -> v.dir.path
        is Vista.Lista -> "lista:" + v.titulo
        is Vista.Papelera -> "papelera"
    }

    private fun guardarPosicion() {
        if (lista.visibility == View.VISIBLE) posiciones[clave(actual)] = lista.firstVisiblePosition
    }

    private fun ir(v: Vista) {
        guardarPosicion()
        seleccion.clear()
        pila.add(v)
        mostrar()
    }

    private fun refrescar() {
        guardarPosicion()
        mostrar()
    }

    private fun mostrar() {
        val v = actual
        when (v) {
            is Vista.Inicio -> {
                tituloBase = "Archivos JAT"
                ruta.visibility = View.GONE
                lista.visibility = View.GONE
                vacio.visibility = View.GONE
                cargando.visibility = View.GONE
                scrollInicio.visibility = View.VISIBLE
                filas = emptyList()
                construirInicio()
                actualizarBarras()
            }
            is Vista.Carpeta -> cargarCarpeta(v)
            is Vista.Lista -> cargarLista(v)
            is Vista.Papelera -> cargarPapelera()
        }
    }

    private fun mostrarCargando() {
        scrollInicio.visibility = View.GONE
        vacio.visibility = View.GONE
        lista.visibility = View.GONE
        cargando.visibility = View.VISIBLE
        actualizarBarras()
    }

    private fun ponerFilas(nuevas: List<Fila>, textoVacio: String) {
        filas = nuevas
        val presentes = nuevas.map { it.file }.toHashSet()
        seleccion.retainAll(presentes)
        cargando.visibility = View.GONE
        scrollInicio.visibility = View.GONE
        if (nuevas.isEmpty()) {
            lista.visibility = View.GONE
            vacio.visibility = View.VISIBLE
            vacio.text = textoVacio
        } else {
            vacio.visibility = View.GONE
            lista.visibility = View.VISIBLE
            adaptador.notifyDataSetChanged()
            val pos = posiciones[clave(actual)] ?: 0
            lista.setSelection(pos.coerceAtMost(nuevas.size - 1))
        }
        actualizarBarras()
    }

    private fun nombreVisible(dir: File): String {
        for ((nombre, raiz) in volumenes()) if (dir.path == raiz.path) return nombre
        return dir.name
    }

    private fun rutaVisible(dir: File): String {
        for ((nombre, raiz) in volumenes()) {
            if (dir.path == raiz.path) return "$nombre ›"
            if (dir.path.startsWith(raiz.path + "/")) {
                return nombre + " › " + dir.path.substring(raiz.path.length + 1).replace("/", " › ")
            }
        }
        return dir.path
    }

    private fun filaDe(f: File, ocultos: Boolean, conCarpeta: Boolean): Fila {
        val esCarpeta = f.isDirectory
        val donde = if (conCarpeta) "  ·  en " + (f.parentFile?.let { nombreVisible(it) } ?: "") else ""
        val detalle = if (esCarpeta) {
            val n = f.list()?.count { ocultos || !it.startsWith(".") } ?: 0
            "$n elemento${if (n == 1) "" else "s"}  ·  ${Tipos.fecha(f.lastModified())}$donde"
        } else {
            "${Tipos.tamano(f.length())}  ·  ${Tipos.fecha(f.lastModified())}$donde"
        }
        return Fila(f, f.name, detalle, esCarpeta)
    }

    private fun ordenar(lista: List<File>, orden: Int): List<File> {
        val cmp: Comparator<File> = when (orden) {
            1 -> compareByDescending<File> { it.lastModified() }
            2 -> compareByDescending<File> { if (it.isDirectory) 0L else it.length() }
            3 -> compareBy<File> { it.extension.lowercase() }.thenBy { it.name.lowercase() }
            else -> compareBy<File> { it.name.lowercase() }
        }
        return lista.sortedWith(compareBy<File> { !it.isDirectory }.then(cmp))
    }

    private fun cargarCarpeta(v: Vista.Carpeta) {
        tituloBase = nombreVisible(v.dir)
        ruta.text = rutaVisible(v.dir) + "   ▾"
        ruta.visibility = View.VISIBLE
        mostrarCargando()
        val token = ++carga
        val ocultos = Datos.ocultos(this)
        val orden = Datos.orden(this)
        thread {
            val hijos = v.dir.listFiles()
            val nuevas = if (hijos == null) emptyList() else
                ordenar(hijos.filter { ocultos || !it.name.startsWith(".") }, orden).map { filaDe(it, ocultos, false) }
            val textoVacio = when {
                !v.dir.exists() -> "Esta carpeta ya no existe."
                hijos == null -> "Android no deja abrir esta carpeta."
                else -> "Esta carpeta está vacía."
            }
            runOnUiThread { if (token == carga) ponerFilas(nuevas, textoVacio) }
        }
    }

    private fun cargarLista(v: Vista.Lista) {
        tituloBase = v.titulo
        ruta.visibility = View.GONE
        mostrarCargando()
        val token = ++carga
        val ocultos = Datos.ocultos(this)
        val previo = v.resultado
        thread {
            val archivos = previo?.filter { it.exists() } ?: v.cargar()
            v.resultado = archivos
            val nuevas = archivos.map { filaDe(it, ocultos, v.conCarpeta) }
            runOnUiThread {
                if (token == carga) {
                    ponerFilas(nuevas, "No se encontró nada.")
                    if (nuevas.isNotEmpty()) {
                        ruta.text = "${nuevas.size} resultado${if (nuevas.size == 1) "" else "s"}"
                        ruta.visibility = View.VISIBLE
                    }
                }
            }
        }
    }

    private fun cargarPapelera() {
        tituloBase = "🗑️ Papelera JAT"
        ruta.text = "Se vacía sola después de 30 días. Toque un elemento para recuperarlo."
        ruta.visibility = View.VISIBLE
        mostrarCargando()
        val token = ++carga
        thread {
            val nuevas = Papelera.leer().filter { it.archivo().exists() }.sortedByDescending { it.fecha }.map {
                val desde = File(it.original).parentFile?.let { p -> rutaVisible(p) } ?: ""
                Fila(it.archivo(), it.nombre(),
                    "Borrado el ${Tipos.fecha(it.fecha)}  ·  ${Tipos.tamano(it.tamano)}\nEstaba en: $desde",
                    it.archivo().isDirectory, it)
            }
            runOnUiThread { if (token == carga) ponerFilas(nuevas, "La papelera está vacía. 👍") }
        }
    }

    // =====================================================================
    // Pantalla de inicio
    // =====================================================================

    private fun volumenes(): List<Pair<String, File>> {
        val out = mutableListOf("Memoria interna" to Environment.getExternalStorageDirectory())
        try {
            val externos = getExternalFilesDirs(null)
            var n = 1
            for (i in 1 until externos.size) {
                val d = externos[i] ?: continue
                val raiz = File(d.path.substringBefore("/Android/data"))
                if (raiz.exists()) {
                    out.add((if (n == 1) "Tarjeta SD" else "Tarjeta SD $n") to raiz)
                    n++
                }
            }
        } catch (ex: Exception) { }
        return out
    }

    private fun seccion(texto: String) {
        inicioCont.addView(TextView(this).apply {
            text = texto
            setTextColor(ACENTO)
            tam(17f)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(4), dp(18), dp(4), dp(8))
        })
    }

    private fun construirInicio() {
        inicioCont.removeAllViews()

        if (!conPermiso) {
            inicioCont.addView(TextView(this).apply {
                text = "📂\n\nPara ver y ordenar sus archivos, Archivos JAT necesita el permiso " +
                    "\"Acceso a todos los archivos\".\n\nToque el botón, active el interruptor y regrese."
                setTextColor(TEXTO)
                tam(19f)
                gravity = Gravity.CENTER
                setPadding(dp(12), dp(40), dp(12), dp(24))
            })
            inicioCont.addView(botonGrande("✅  Dar permiso", ACENTO, FONDO) { pedirPermiso() })
            return
        }

        // Almacenamiento
        for ((nombre, raiz) in volumenes()) inicioCont.addView(tarjetaAlmacen(nombre, raiz))

        // Accesos rápidos
        val r = Environment.getExternalStorageDirectory()
        val accesos = listOf(
            Triple("⬇️", "Descargas", listOf(File(r, "Download"))),
            Triple("📷", "Cámara", listOf(File(r, "DCIM/Camera"), File(r, "DCIM"))),
            Triple("💬", "WhatsApp", listOf(File(r, "Android/media/com.whatsapp/WhatsApp/Media"), File(r, "WhatsApp/Media"))),
            Triple("📸", "Capturas", listOf(File(r, "DCIM/Screenshots"), File(r, "Pictures/Screenshots"))),
            Triple("📄", "Documentos", listOf(File(r, "Documents"))),
            Triple("🖼️", "Imágenes", listOf(File(r, "Pictures"))),
            Triple("🎵", "Música", listOf(File(r, "Music"))),
            Triple("🎬", "Películas", listOf(File(r, "Movies"))),
            Triple("✈️", "Telegram", listOf(File(r, "Download/Telegram"), File(r, "Telegram")))
        ).mapNotNull { (e, n, opciones) -> opciones.firstOrNull { it.isDirectory }?.let { Triple(e, n, it) } }
        seccion("Accesos rápidos")
        cuadricula(accesos.map { (e, n, dir) -> Triple(e, n) { ir(Vista.Carpeta(dir)) } })

        // Por tipo
        seccion("Buscar por tipo")
        val c = this
        cuadricula(listOf(
            Triple("🖼️", "Imágenes") { ir(Vista.Lista("🖼️ Imágenes", true) { Operaciones.imagenes(c) }) },
            Triple("🎬", "Videos") { ir(Vista.Lista("🎬 Videos", true) { Operaciones.videos(c) }) },
            Triple("🎵", "Audios") { ir(Vista.Lista("🎵 Audios", true) { Operaciones.audios(c) }) },
            Triple("📄", "Documentos") { ir(Vista.Lista("📄 Documentos", true) { Operaciones.documentos(c) }) },
            Triple("🤖", "Instaladores APK") { ir(Vista.Lista("🤖 Instaladores APK", true) { Operaciones.apks(c) }) },
            Triple("🗜️", "Comprimidos") { ir(Vista.Lista("🗜️ Comprimidos", true) { Operaciones.comprimidos(c) }) },
            Triple("🐘", "Más de 100 MB") { ir(Vista.Lista("🐘 Archivos grandes", true) { Operaciones.grandes(c) }) },
            Triple("🕒", "Últimos 7 días") { ir(Vista.Lista("🕒 Últimos 7 días", true) { Operaciones.recientes(c) }) }
        ))

        // Favoritos
        val favs = Datos.favoritos(this).map { File(it) }
        seccion("⭐ Favoritos")
        if (favs.isEmpty()) {
            inicioCont.addView(TextView(this).apply {
                text = "Abra una carpeta y en ⋮ toque \"Agregar a favoritos\"."
                setTextColor(TENUE)
                tam(15f)
                setPadding(dp(6), 0, dp(6), dp(4))
            })
        } else {
            for (f in favs) {
                inicioCont.addView(filaInicio("⭐", f.name, rutaVisible(f), {
                    if (f.isDirectory) ir(Vista.Carpeta(f)) else aviso("Esa carpeta ya no existe.")
                }, {
                    confirmar("¿Quitar \"${f.name}\" de favoritos?", "Quitar") {
                        Datos.setFavoritos(this, Datos.favoritos(this).filter { it != f.path })
                        construirInicio()
                    }
                }))
            }
        }

        // Otros
        seccion("Otros")
        val items = Papelera.leer().filter { it.archivo().exists() }
        val tamPapelera = items.sumOf { it.tamano }
        inicioCont.addView(filaInicio("🗑️", "Papelera JAT",
            if (items.isEmpty()) "Vacía" else "${items.size} elemento(s)  ·  ${Tipos.tamano(tamPapelera)}",
            { ir(Vista.Papelera) }, null))
        inicioCont.addView(filaInicio("🔠", "Tamaño de letra", "Toque para agrandar o achicar las letras",
            { elegirLetra() }, null))
        inicioCont.addView(filaInicio("💾", "Respaldo de ajustes", "Descargas › ArchivosJAT › respaldo_archivos_jat.json",
            { aviso("Sus favoritos y ajustes se guardan solos en:\nDescargas › ArchivosJAT\n\nSi reinstala la app, se recuperan automáticamente.\nLo que borra va a la carpeta PapeleraJAT de la memoria interna.") }, null))
    }

    private fun tarjetaAlmacen(nombre: String, raiz: File): View {
        val caja = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = fondoRedondo(TARJETA)
            setPadding(dp(16), dp(14), dp(16), dp(16))
            setOnClickListener { ir(Vista.Carpeta(raiz)) }
        }
        var total = 0L
        var libre = 0L
        try {
            val s = StatFs(raiz.path)
            total = s.totalBytes
            libre = s.availableBytes
        } catch (ex: Exception) { }
        val usado = total - libre
        caja.addView(TextView(this).apply {
            text = (if (nombre.startsWith("Tarjeta")) "💳  " else "📱  ") + nombre
            setTextColor(TEXTO)
            tam(19f)
            typeface = Typeface.DEFAULT_BOLD
        })
        val pct = if (total > 0) (usado * 100 / total).toInt() else 0
        val barra = FrameLayout(this).apply {
            background = fondoRedondo(0xFF2E3A5E.toInt(), 6)
        }
        val lleno = View(this).apply {
            background = fondoRedondo(if (pct >= 90) ROJO else ACENTO, 6)
        }
        barra.addView(lleno, FrameLayout.LayoutParams(0, -1))
        barra.post {
            lleno.layoutParams = FrameLayout.LayoutParams(barra.width * pct / 100, -1)
        }
        caja.addView(barra, LinearLayout.LayoutParams(-1, dp(14)).apply { topMargin = dp(10); bottomMargin = dp(8) })
        caja.addView(TextView(this).apply {
            text = "Usado ${Tipos.tamano(usado)} de ${Tipos.tamano(total)}  ($pct%)\nLibre: ${Tipos.tamano(libre)}"
            setTextColor(TENUE)
            tam(15f)
        })
        val envoltura = LinearLayout(this)
        envoltura.setPadding(0, dp(6), 0, dp(6))
        envoltura.addView(caja, LinearLayout.LayoutParams(-1, -2))
        return envoltura
    }

    private fun cuadricula(items: List<Triple<String, String, () -> Unit>>) {
        var i = 0
        while (i < items.size) {
            val fila = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            for (j in 0 until 2) {
                val item = items.getOrNull(i + j)
                val celda = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(12), dp(14), dp(10), dp(14))
                }
                if (item != null) {
                    celda.background = fondoRedondo(TARJETA)
                    celda.addView(TextView(this).apply { text = item.first; tam(24f) })
                    celda.addView(TextView(this).apply {
                        text = item.second
                        setTextColor(TEXTO)
                        tam(16f)
                        typeface = Typeface.DEFAULT_BOLD
                        setPadding(dp(10), 0, 0, 0)
                    })
                    celda.setOnClickListener { item.third() }
                }
                fila.addView(celda, LinearLayout.LayoutParams(0, -2, 1f).apply {
                    setMargins(dp(4), dp(4), dp(4), dp(4))
                })
            }
            inicioCont.addView(fila)
            i += 2
        }
    }

    private fun filaInicio(emoji: String, nombre: String, detalle: String, alTocar: () -> Unit, alMantener: (() -> Unit)?): View {
        val caja = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = fondoRedondo(TARJETA)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            setOnClickListener { alTocar() }
            if (alMantener != null) setOnLongClickListener { alMantener(); true }
        }
        caja.addView(TextView(this).apply { text = emoji; tam(24f) })
        val textos = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), 0, 0, 0)
        }
        textos.addView(TextView(this).apply {
            text = nombre
            setTextColor(TEXTO)
            tam(17f)
            typeface = Typeface.DEFAULT_BOLD
        })
        textos.addView(TextView(this).apply {
            text = detalle
            setTextColor(TENUE)
            tam(13f)
        })
        caja.addView(textos, LinearLayout.LayoutParams(0, -2, 1f))
        val envoltura = LinearLayout(this)
        envoltura.setPadding(dp(4), dp(4), dp(4), dp(4))
        envoltura.addView(caja, LinearLayout.LayoutParams(-1, -2))
        return envoltura
    }

    private fun botonGrande(texto: String, fondo: Int, colorTexto: Int, alTocar: () -> Unit): View =
        TextView(this).apply {
            text = texto
            setTextColor(colorTexto)
            tam(19f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            background = fondoRedondo(fondo)
            setPadding(dp(16), dp(16), dp(16), dp(16))
            setOnClickListener { alTocar() }
        }

    // =====================================================================
    // Lista de archivos
    // =====================================================================

    private class Ficha(
        val raiz: LinearLayout,
        val fondo: GradientDrawable,
        val imagen: ImageView,
        val emoji: TextView,
        val marca: TextView,
        val nombre: TextView,
        val detalle: TextView
    )

    private inner class Adaptador : BaseAdapter() {
        override fun getCount() = filas.size
        override fun getItem(p: Int): Any = filas[p]
        override fun getItemId(p: Int) = p.toLong()

        override fun getView(p: Int, convertView: View?, parent: ViewGroup?): View {
            val h = (convertView?.tag as? Ficha) ?: crearFicha()
            val f = filas[p]
            h.nombre.text = f.nombre
            h.detalle.text = f.detalle
            val sel = f.file in seleccion
            h.fondo.setColor(if (sel) TARJETA_SEL else TARJETA)
            h.marca.visibility = if (sel) View.VISIBLE else View.GONE
            val tipo = Tipos.tipo(f.file, f.esCarpeta)
            h.emoji.text = Tipos.emoji(tipo)
            h.emoji.visibility = View.VISIBLE
            h.imagen.setImageDrawable(null)
            h.imagen.visibility = View.GONE
            h.imagen.tag = null
            if (Tipos.tieneMiniatura(tipo)) Miniaturas.cargar(this@MainActivity, f.file, tipo, h.imagen, h.emoji)
            return h.raiz
        }
    }

    private fun crearFicha(): Ficha {
        val fondo = fondoRedondo(TARJETA)
        val raiz = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = fondo
            setPadding(dp(10), dp(10), dp(12), dp(10))
        }
        val icono = FrameLayout(this)
        val imagen = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            clipToOutline = true
            background = fondoRedondo(0xFF000000.toInt(), 8)
        }
        val emoji = TextView(this).apply {
            tam(30f)
            gravity = Gravity.CENTER
        }
        val marca = TextView(this).apply {
            text = "✔"
            setTextColor(FONDO)
            tam(14f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(ACENTO) }
        }
        val lado = dp(58)
        icono.addView(imagen, FrameLayout.LayoutParams(lado, lado))
        icono.addView(emoji, FrameLayout.LayoutParams(lado, lado))
        icono.addView(marca, FrameLayout.LayoutParams(dp(24), dp(24), Gravity.TOP or Gravity.END))
        raiz.addView(icono, LinearLayout.LayoutParams(lado, lado))

        val textos = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), 0, 0, 0)
        }
        val nombre = TextView(this).apply {
            setTextColor(TEXTO)
            tam(17f)
            typeface = Typeface.DEFAULT_BOLD
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        }
        val detalle = TextView(this).apply {
            setTextColor(TENUE)
            tam(13.5f)
            maxLines = 3
        }
        textos.addView(nombre)
        textos.addView(detalle)
        raiz.addView(textos, LinearLayout.LayoutParams(0, -2, 1f))
        val h = Ficha(raiz, fondo, imagen, emoji, marca, nombre, detalle)
        raiz.tag = h
        return h
    }

    private fun tocarFila(pos: Int) {
        val f = filas.getOrNull(pos) ?: return
        if (seleccion.isNotEmpty()) {
            alternar(f.file)
            return
        }
        when {
            actual is Vista.Papelera -> f.item?.let { opcionesPapelera(listOf(it)) }
            f.esCarpeta -> ir(Vista.Carpeta(f.file))
            else -> abrir(f.file)
        }
    }

    private fun alternar(f: File) {
        if (actual is Vista.Inicio) return
        if (!seleccion.remove(f)) seleccion.add(f)
        adaptador.notifyDataSetChanged()
        actualizarBarras()
    }

    // =====================================================================
    // Barras de abajo (selección y pegar)
    // =====================================================================

    private fun botonBarra(emoji: String, texto: String, alTocar: () -> Unit): View =
        LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(2), dp(4), dp(2), dp(4))
            val tv = TypedValue()
            theme.resolveAttribute(android.R.attr.selectableItemBackground, tv, true)
            setBackgroundResource(tv.resourceId)
            addView(TextView(this@MainActivity).apply { text = emoji; tam(22f); gravity = Gravity.CENTER })
            addView(TextView(this@MainActivity).apply {
                text = texto
                setTextColor(TEXTO)
                tam(13f)
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                maxLines = 1
            })
            setOnClickListener { alTocar() }
        }

    private fun actualizarBarras() {
        val enSel = seleccion.isNotEmpty()
        titulo.text = if (enSel) "${seleccion.size} seleccionado${if (seleccion.size == 1) "" else "s"}" else tituloBase
        btnAtras.visibility = if (pila.size > 1 || enSel) View.VISIBLE else View.GONE
        btnBuscar.visibility = if (!enSel && conPermiso && actual !is Vista.Papelera) View.VISIBLE else View.GONE
        btnMenu.visibility = if (conPermiso) View.VISIBLE else View.GONE

        barraSel.removeAllViews()
        if (enSel) {
            val lp = { LinearLayout.LayoutParams(0, -2, 1f) }
            if (actual is Vista.Papelera) {
                barraSel.addView(botonBarra("♻️", "Recuperar") { opcionRecuperar() }, lp())
                barraSel.addView(botonBarra("🔥", "Borrar ya") { opcionBorrarPapelera() }, lp())
                barraSel.addView(botonBarra("☑️", "Todo") { seleccionarTodo() }, lp())
            } else {
                barraSel.addView(botonBarra("📋", "Copiar") { alPortapapeles(false) }, lp())
                barraSel.addView(botonBarra("✂️", "Mover") { alPortapapeles(true) }, lp())
                barraSel.addView(botonBarra("📤", "Enviar") { compartir(seleccion.toList()) }, lp())
                barraSel.addView(botonBarra("🗑️", "Borrar") { borrar(seleccion.toList()) }, lp())
                barraSel.addView(botonBarra("⋯", "Más") { masOpciones() }, lp())
            }
            barraSel.visibility = View.VISIBLE
        } else {
            barraSel.visibility = View.GONE
        }

        barraPegar.removeAllViews()
        if (portapapeles.isNotEmpty() && !enSel) {
            val n = portapapeles.size
            val puede = actual is Vista.Carpeta
            val pegar = TextView(this).apply {
                text = if (puede) (if (cortar) "📥 Mover aquí ($n)" else "📥 Pegar aquí ($n)")
                else "Abra la carpeta donde quiere ${if (cortar) "moverlo" else "pegarlo"} ($n)"
                setTextColor(if (puede) FONDO else TEXTO)
                tam(17f)
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                background = fondoRedondo(if (puede) ACENTO else 0xFF2E3A5E.toInt())
                setPadding(dp(10), dp(14), dp(10), dp(14))
                setOnClickListener { if (puede) pegar() }
            }
            val cancelar = TextView(this).apply {
                text = "✕"
                setTextColor(TEXTO)
                tam(20f)
                gravity = Gravity.CENTER
                setPadding(dp(18), dp(10), dp(18), dp(10))
                setOnClickListener {
                    portapapeles = emptyList()
                    actualizarBarras()
                }
            }
            barraPegar.addView(pegar, LinearLayout.LayoutParams(0, -2, 1f))
            barraPegar.addView(cancelar)
            barraPegar.visibility = View.VISIBLE
        } else {
            barraPegar.visibility = View.GONE
        }
    }

    private fun seleccionarTodo() {
        if (filas.isEmpty()) return
        if (seleccion.size == filas.size) seleccion.clear() else filas.forEach { seleccion.add(it.file) }
        adaptador.notifyDataSetChanged()
        actualizarBarras()
    }

    // =====================================================================
    // Diálogos de ayuda
    // =====================================================================

    private fun aviso(texto: String) {
        AlertDialog.Builder(this, TEMA_DIALOGO).setMessage(texto).setPositiveButton("Entendido", null).show()
            .agrandar()
    }

    private fun toast(texto: String) = Toast.makeText(this, texto, Toast.LENGTH_LONG).show()

    private fun confirmar(texto: String, boton: String, accion: () -> Unit) {
        AlertDialog.Builder(this, TEMA_DIALOGO)
            .setMessage(texto)
            .setPositiveButton(boton) { _, _ -> accion() }
            .setNegativeButton("Cancelar", null)
            .show().agrandar()
    }

    private fun AlertDialog.agrandar(): AlertDialog {
        findViewById<TextView>(android.R.id.message)?.tam(18f)
        getButton(AlertDialog.BUTTON_POSITIVE)?.tam(16f)
        getButton(AlertDialog.BUTTON_NEGATIVE)?.tam(16f)
        getButton(AlertDialog.BUTTON_NEUTRAL)?.tam(16f)
        return this
    }

    /** Lista de opciones con letra grande. */
    private fun elegir(tituloTxt: String?, opciones: List<Pair<String, () -> Unit>>) {
        val textos = opciones.map { it.first }
        val ad = object : ArrayAdapter<String>(this, android.R.layout.simple_list_item_1, textos) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val v = super.getView(position, convertView, parent) as TextView
                v.tam(18f)
                v.setPadding(dp(20), dp(14), dp(20), dp(14))
                return v
            }
        }
        val b = AlertDialog.Builder(this, TEMA_DIALOGO)
        if (tituloTxt != null) b.setTitle(tituloTxt)
        b.setAdapter(ad) { _, i -> opciones[i].second() }
        b.setNegativeButton("Cerrar", null)
        b.show().agrandar()
    }

    private fun pedirTexto(tituloTxt: String, inicial: String, boton: String, seleccionarHasta: Int, accion: (String) -> Unit) {
        val campo = EditText(this).apply {
            setText(inicial)
            tam(19f)
            setSingleLine()
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            imeOptions = EditorInfo.IME_ACTION_DONE
            setSelection(0, seleccionarHasta.coerceIn(0, inicial.length))
        }
        val marco = FrameLayout(this).apply { setPadding(dp(20), dp(8), dp(20), 0); addView(campo) }
        val d = AlertDialog.Builder(this, TEMA_DIALOGO)
            .setTitle(tituloTxt)
            .setView(marco)
            .setPositiveButton(boton) { _, _ -> accion(campo.text.toString().trim()) }
            .setNegativeButton("Cancelar", null)
            .create()
        d.window?.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
        d.show()
        d.agrandar()
        campo.requestFocus()
    }

    /** Ejecuta un trabajo largo con una ventana de progreso que se puede cancelar. */
    private fun conProgreso(
        tituloTxt: String,
        trabajo: (aviso: (String) -> Unit, cancelado: () -> Boolean) -> Unit,
        alTerminar: (error: String?) -> Unit
    ) {
        var cancelado = false
        val texto = TextView(this).apply { setTextColor(TENUE); tam(15f); maxLines = 2; ellipsize = TextUtils.TruncateAt.MIDDLE }
        val caja = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(22), dp(18), dp(22), dp(8))
            addView(ProgressBar(this@MainActivity), LinearLayout.LayoutParams(dp(40), dp(40)))
            addView(texto, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(16) })
        }
        val d = AlertDialog.Builder(this, TEMA_DIALOGO)
            .setTitle(tituloTxt)
            .setView(caja)
            .setCancelable(false)
            .setNegativeButton("Cancelar") { _, _ -> cancelado = true }
            .show()
        var ultimo = 0L
        thread {
            val error = try {
                trabajo({ nombre ->
                    val ahora = System.currentTimeMillis()
                    if (ahora - ultimo > 200) {
                        ultimo = ahora
                        runOnUiThread { texto.text = nombre }
                    }
                }, { cancelado })
                null
            } catch (ex: Operaciones.Cancelado) {
                "Se canceló. Lo que ya estaba hecho se mantiene."
            } catch (e: Exception) {
                e.message ?: "Ocurrió un error."
            }
            runOnUiThread {
                try { d.dismiss() } catch (ex: Exception) { }
                alTerminar(error)
            }
        }
    }

    private fun escanear(rutas: Collection<String>) {
        if (rutas.isEmpty()) return
        try { MediaScannerConnection.scanFile(applicationContext, rutas.toTypedArray(), null, null) } catch (ex: Exception) { }
    }

    // =====================================================================
    // Abrir, compartir
    // =====================================================================

    private fun uriDe(f: File): Uri = FileProvider.getUriForFile(this, "$packageName.archivos", f)

    private fun abrir(f: File, elegirApp: Boolean = false) {
        if (Tipos.porExtension(f.extension) == Tipo.APK && Build.VERSION.SDK_INT >= 26 &&
            !packageManager.canRequestPackageInstalls()
        ) {
            confirmar("Para instalar apps desde aquí, Android pide permitir \"Instalar apps desconocidas\" para Archivos JAT.\n\nActívelo y regrese.", "Abrir ajuste") {
                try {
                    startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName")))
                } catch (ex: Exception) { }
            }
            return
        }
        try {
            val i = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uriDe(f), Tipos.mime(f))
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            }
            startActivity(if (elegirApp) Intent.createChooser(i, "Abrir con…") else i)
        } catch (ex: ActivityNotFoundException) {
            confirmar("No hay una app que abra este tipo de archivo.\n¿Probar con cualquier app?", "Probar") {
                try {
                    val i = Intent(Intent.ACTION_VIEW).apply {
                        setDataAndType(uriDe(f), "*/*")
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    startActivity(Intent.createChooser(i, "Abrir con…"))
                } catch (ex: Exception) { toast("No se pudo abrir.") }
            }
        } catch (e: Exception) {
            toast("No se pudo abrir: ${e.message}")
        }
    }

    private fun compartir(sel: List<File>) {
        val archivos = sel.filter { it.isFile }
        if (archivos.isEmpty()) {
            aviso("Las carpetas no se pueden enviar. Entre a la carpeta y seleccione los archivos.")
            return
        }
        try {
            val i = if (archivos.size == 1) {
                Intent(Intent.ACTION_SEND).apply {
                    type = Tipos.mime(archivos[0])
                    putExtra(Intent.EXTRA_STREAM, uriDe(archivos[0]))
                }
            } else {
                val mimes = archivos.map { Tipos.mime(it) }.toSet()
                Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                    type = if (mimes.size == 1) mimes.first() else "*/*"
                    putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(archivos.map { uriDe(it) }))
                }
            }
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            startActivity(Intent.createChooser(i, "Enviar con…"))
            if (archivos.size < sel.size) toast("Las carpetas no se envían, solo los archivos.")
        } catch (e: Exception) {
            toast("No se pudo enviar: ${e.message}")
        }
    }

    // =====================================================================
    // Copiar / mover / pegar
    // =====================================================================

    private fun alPortapapeles(mover: Boolean) {
        portapapeles = seleccion.toList()
        cortar = mover
        seleccion.clear()
        adaptador.notifyDataSetChanged()
        actualizarBarras()
        toast("Ahora abra la carpeta destino y toque \"${if (mover) "Mover aquí" else "Pegar aquí"}\".")
    }

    private fun pegar() {
        val dir = (actual as? Vista.Carpeta)?.dir ?: return
        val items = portapapeles.filter { it.exists() }
        if (items.isEmpty()) {
            portapapeles = emptyList()
            actualizarBarras()
            toast("Los archivos ya no existen.")
            return
        }
        for (it in items) {
            if (it.isDirectory && Operaciones.dentroDe(dir, it)) {
                aviso("No se puede poner la carpeta \"${it.name}\" dentro de sí misma.")
                return
            }
        }
        val mover = cortar
        val rutasViejas = ArrayList<String>()
        val rutasNuevas = ArrayList<String>()
        conProgreso(if (mover) "Moviendo…" else "Copiando…", { avisar, cancelado ->
            for (f in items) {
                if (mover && f.parentFile?.path == dir.path) continue
                val viejas = if (mover) Operaciones.rutas(f) else emptyList()
                val nuevo = if (mover) Operaciones.mover(f, dir, avisar, cancelado)
                else Operaciones.copiar(f, dir, avisar, cancelado)
                rutasViejas.addAll(viejas)
                rutasNuevas.addAll(Operaciones.rutas(nuevo))
            }
        }) { error ->
            escanear(rutasViejas + rutasNuevas)
            portapapeles = emptyList()
            if (error != null) aviso(error) else toast(if (mover) "Movido ✔" else "Copiado ✔")
            refrescar()
        }
    }

    // =====================================================================
    // Borrar / papelera
    // =====================================================================

    private fun borrar(sel: List<File>) {
        val n = sel.size
        val que = if (n == 1) "\"${sel[0].name}\"" else "$n elementos"
        val d = AlertDialog.Builder(this, TEMA_DIALOGO)
            .setMessage("¿Borrar $que?\n\nSe enviará a la Papelera JAT y podrá recuperarlo durante 30 días.")
            .setPositiveButton("A la papelera") { _, _ -> enviarAPapelera(sel) }
            .setNeutralButton("Borrar para siempre") { _, _ ->
                confirmar("⚠️ ¿Borrar $que PARA SIEMPRE?\n\nNo se podrá recuperar.", "Sí, borrar") { borrarDefinitivo(sel) }
            }
            .setNegativeButton("Cancelar", null)
            .show()
        d.agrandar()
        d.getButton(AlertDialog.BUTTON_NEUTRAL)?.setTextColor(ROJO)
    }

    private fun enviarAPapelera(sel: List<File>) {
        val rutasViejas = ArrayList<String>()
        conProgreso("Enviando a la papelera…", { avisar, cancelado ->
            for (f in sel) {
                if (cancelado()) throw Operaciones.Cancelado()
                avisar(f.name)
                val viejas = Operaciones.rutas(f)
                if (Papelera.estaDentro(f)) f.deleteRecursively() else Papelera.enviar(f, cancelado)
                rutasViejas.addAll(viejas)
            }
        }) { error ->
            escanear(rutasViejas)
            seleccion.clear()
            if (error != null) aviso(error) else toast("Enviado a la papelera ✔")
            refrescar()
        }
    }

    private fun borrarDefinitivo(sel: List<File>) {
        val rutasViejas = ArrayList<String>()
        conProgreso("Borrando…", { avisar, cancelado ->
            for (f in sel) {
                if (cancelado()) throw Operaciones.Cancelado()
                avisar(f.name)
                rutasViejas.addAll(Operaciones.rutas(f))
                if (!f.deleteRecursively()) throw Exception("No se pudo borrar \"${f.name}\".")
            }
        }) { error ->
            escanear(rutasViejas)
            seleccion.clear()
            if (error != null) aviso(error) else toast("Borrado ✔")
            refrescar()
        }
    }

    private fun itemsSeleccionados(): List<ec.jat.archivos.Papelera.Item> =
        filas.filter { it.file in seleccion }.mapNotNull { it.item }

    private fun opcionRecuperar() = recuperar(itemsSeleccionados())
    private fun opcionBorrarPapelera() {
        val items = itemsSeleccionados()
        confirmar("⚠️ ¿Borrar ${items.size} elemento(s) PARA SIEMPRE?\n\nNo se podrá recuperar.", "Sí, borrar") {
            conProgreso("Borrando…", { _, _ -> items.forEach { Papelera.borrar(it) } }) { error ->
                seleccion.clear()
                if (error != null) aviso(error)
                refrescar()
            }
        }
    }

    private fun opcionesPapelera(items: List<ec.jat.archivos.Papelera.Item>) {
        val it0 = items.first()
        elegir(it0.nombre(), listOf(
            "♻️  Recuperar (volver a su lugar)" to { recuperar(items) },
            "🔥  Borrar para siempre" to {
                confirmar("⚠️ ¿Borrar \"${it0.nombre()}\" PARA SIEMPRE?", "Sí, borrar") {
                    conProgreso("Borrando…", { _, _ -> items.forEach { Papelera.borrar(it) } }) { error ->
                        if (error != null) aviso(error)
                        refrescar()
                    }
                }
            }
        ))
    }

    private fun recuperar(items: List<ec.jat.archivos.Papelera.Item>) {
        if (items.isEmpty()) return
        val rutasNuevas = ArrayList<String>()
        val lugares = ArrayList<String>()
        conProgreso("Recuperando…", { avisar, cancelado ->
            for (it in items) {
                avisar(it.nombre())
                val nuevo = Papelera.restaurar(it, cancelado)
                rutasNuevas.addAll(Operaciones.rutas(nuevo))
                nuevo.parentFile?.let { p -> lugares.add(rutaVisible(p)) }
            }
        }) { error ->
            escanear(rutasNuevas)
            seleccion.clear()
            if (error != null) aviso(error)
            else aviso("Recuperado ✔\n\nEstá otra vez en:\n" + lugares.distinct().joinToString("\n"))
            refrescar()
        }
    }

    private fun vaciarPapelera() {
        confirmar("⚠️ ¿Vaciar la Papelera JAT?\n\nTodo lo que hay ahí se borrará PARA SIEMPRE.", "Vaciar") {
            conProgreso("Vaciando papelera…", { _, _ -> Papelera.vaciar() }) { error ->
                if (error != null) aviso(error) else toast("Papelera vacía ✔")
                refrescar()
            }
        }
    }

    // =====================================================================
    // Más opciones
    // =====================================================================

    private fun masOpciones() {
        val sel = seleccion.toList()
        if (sel.isEmpty()) return
        val uno = sel.size == 1
        val f = sel[0]
        val ops = mutableListOf<Pair<String, () -> Unit>>()
        if (uno) ops.add("✏️  Cambiar nombre" to { renombrar(f) })
        ops.add("ℹ️  Detalles" to { detalles(sel) })
        ops.add("☑️  Seleccionar todo / ninguno" to { seleccionarTodo() })
        if (uno && f.isFile) ops.add("📲  Abrir con…" to { abrir(f, true) })
        val canciones = sel.filter { Reconocer.esAudio(it) }
        if (canciones.isNotEmpty()) ops.add("🎵  Poner nombre real a ${if (canciones.size == 1) "la canción" else "las ${canciones.size} canciones"}" to { reconocerCanciones(canciones) })
        if (uno && f.isDirectory) ops.add("⭐  Agregar a favoritos" to { agregarFavorito(f) })
        val padre = f.parentFile
        if (actual is Vista.Lista && uno && padre != null) ops.add("📂  Ir a la carpeta donde está" to { ir(Vista.Carpeta(padre)) })
        elegir(if (uno) f.name else "${sel.size} seleccionados", ops)
    }

    private fun renombrar(f: File) {
        val punto = f.name.lastIndexOf('.')
        val hasta = if (f.isFile && punto > 0) punto else f.name.length
        pedirTexto("Cambiar nombre", f.name, "Guardar", hasta) { nuevo ->
            when {
                nuevo.isEmpty() || nuevo == f.name -> { }
                nuevo.contains("/") -> aviso("El nombre no puede llevar \"/\".")
                File(f.parentFile, nuevo).exists() -> aviso("Ya existe algo llamado \"$nuevo\" en esta carpeta.")
                else -> {
                    val destino = File(f.parentFile, nuevo)
                    val viejas = Operaciones.rutas(f)
                    if (f.renameTo(destino)) {
                        if (f.isDirectory || destino.isDirectory) {
                            val favs = Datos.favoritos(this)
                            if (favs.contains(f.path)) Datos.setFavoritos(this, favs.map { if (it == f.path) destino.path else it })
                        }
                        (actual as? Vista.Lista)?.let { v -> v.resultado = v.resultado?.map { if (it == f) destino else it } }
                        escanear(viejas + Operaciones.rutas(destino))
                        seleccion.clear()
                        refrescar()
                    } else {
                        aviso("No se pudo cambiar el nombre.")
                    }
                }
            }
        }
    }

    private fun detalles(sel: List<File>) {
        conProgresoSimple {
            val tam = sel.sumOf { Operaciones.tamano(it) }
            var archivos = 0
            var carpetas = 0
            for (f in sel) {
                if (f.isDirectory) f.walkTopDown().forEach { if (it.isDirectory) carpetas++ else archivos++ }
                else archivos++
            }
            val sb = StringBuilder()
            if (sel.size == 1) {
                val f = sel[0]
                val t = Tipos.tipo(f, f.isDirectory)
                sb.append("Nombre: ${f.name}\n\n")
                sb.append("Tipo: ${Tipos.nombreTipo(t)}\n\n")
                sb.append("Ubicación: ${f.parentFile?.let { rutaVisible(it) } ?: ""}\n\n")
                sb.append("Tamaño: ${Tipos.tamano(tam)}\n\n")
                if (f.isDirectory) sb.append("Contiene: ${archivos} archivo(s) y ${carpetas - 1} carpeta(s)\n\n")
                sb.append("Modificado: ${Tipos.fecha(f.lastModified())}")
            } else {
                sb.append("${sel.size} elementos seleccionados\n\n")
                sb.append("Tamaño total: ${Tipos.tamano(tam)}\n\n")
                sb.append("Archivos: $archivos")
            }
            sb.toString()
        }
    }

    /** Calcula algo en segundo plano y muestra el resultado en un aviso. */
    private fun conProgresoSimple(calcular: () -> String) {
        var res = ""
        conProgreso("Calculando…", { _, _ -> res = calcular() }) { error -> aviso(error ?: res) }
    }

    private fun agregarFavorito(dir: File) {
        val favs = Datos.favoritos(this)
        if (favs.contains(dir.path)) {
            toast("Ya está en favoritos.")
        } else {
            favs.add(dir.path)
            Datos.setFavoritos(this, favs)
            toast("⭐ Agregado a favoritos (aparece en Inicio)")
        }
        seleccion.clear()
        adaptador.notifyDataSetChanged()
        actualizarBarras()
    }

    // =====================================================================
    // Menú ⋮, buscar, ruta
    // =====================================================================

    private fun mostrarMenu() {
        val ops = mutableListOf<Pair<String, () -> Unit>>()
        when (val v = actual) {
            is Vista.Carpeta -> {
                ops.add("➕  Nueva carpeta" to { nuevaCarpeta(v.dir) })
                ops.add("↕️  Ordenar por…" to { elegirOrden() })
                ops.add("☑️  Seleccionar todo" to { seleccionarTodo() })
                ops.add("🎵  Poner nombre real a las canciones de aquí" to {
                    reconocerCanciones((v.dir.listFiles() ?: emptyArray()).filter { Reconocer.esAudio(it) }.sortedBy { it.name.lowercase() })
                })
                val favs = Datos.favoritos(this)
                if (favs.contains(v.dir.path)) ops.add("⭐  Quitar de favoritos" to {
                    Datos.setFavoritos(this, favs.filter { it != v.dir.path })
                    toast("Quitado de favoritos.")
                }) else ops.add("⭐  Agregar a favoritos" to { agregarFavorito(v.dir) })
                ops.add((if (Datos.ocultos(this)) "🙈  Esconder archivos ocultos" else "👁️  Mostrar archivos ocultos") to {
                    Datos.setOcultos(this, !Datos.ocultos(this))
                    refrescar()
                })
                ops.add("🏠  Ir al inicio" to { irInicio() })
            }
            is Vista.Lista -> {
                ops.add("☑️  Seleccionar todo" to { seleccionarTodo() })
                ops.add("🔄  Volver a buscar" to { v.resultado = null; refrescar() })
                ops.add("🏠  Ir al inicio" to { irInicio() })
            }
            is Vista.Papelera -> {
                ops.add("☑️  Seleccionar todo" to { seleccionarTodo() })
                ops.add("♻️  Recuperar todo" to { recuperar(filas.mapNotNull { it.item }) })
                ops.add("🔥  Vaciar papelera" to { vaciarPapelera() })
            }
            is Vista.Inicio -> {
                ops.add("🗑️  Abrir Papelera JAT" to { ir(Vista.Papelera) })
                ops.add("🔥  Vaciar papelera" to { vaciarPapelera() })
            }
        }
        if (Datos.ultimoLote() != null) ops.add("↩️  Deshacer el último cambio de nombres de canciones" to { deshacerRenombrado() })
        ops.add("🔑  Clave de AcoustID (reconocer canciones)" to { cambiarClave() })
        ops.add("🔠  Tamaño de letra" to { elegirLetra() })
        elegir(null, ops)
    }

    // =====================================================================
    // Canciones: reconocerlas y ponerles su nombre real
    // =====================================================================

    private fun reconocerCanciones(archivos: List<File>) {
        val audios = archivos.filter { Reconocer.esAudio(it) }
        if (audios.isEmpty()) {
            aviso("En esta carpeta no hay canciones.")
            return
        }
        if (Datos.claveAcoustid(this).isEmpty()) {
            cambiarClave { reconocerCanciones(audios) }
            return
        }
        var res: Reconocer.Resultado? = null
        conProgreso("🎵 Reconociendo canciones", { avance, cancelado ->
            res = Reconocer.revisar(this, audios, avance, cancelado)
        }) { error ->
            val r = res
            if (r == null) aviso(error ?: "No se pudo revisar las canciones.") else mostrarPropuestas(r)
        }
    }

    private fun mostrarPropuestas(r: Reconocer.Resultado) {
        val resumen = StringBuilder()
        if (r.yaBien > 0) resumen.append("✔ ${r.yaBien} ya tenían su nombre correcto.\n")
        if (r.sinReconocer.isNotEmpty()) resumen.append("❓ ${r.sinReconocer.size} no se pudieron reconocer y se quedan como están.\n")
        if (r.avisoError != null) resumen.append("⚠️ ${r.avisoError}\n")
        if (r.propuestas.isEmpty()) {
            aviso(if (resumen.isEmpty()) "No encontré nombres nuevos para estas canciones." else resumen.toString().trim())
            return
        }
        val caja = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(8), dp(18), dp(8))
        }
        caja.addView(TextView(this).apply {
            text = "Revise los nombres nuevos. Quite la marca a los que no quiera cambiar." +
                if (resumen.isNotEmpty()) "\n\n" + resumen.toString().trim() else ""
            setTextColor(TENUE)
            tam(15f)
            setPadding(0, 0, 0, dp(10))
        })
        val marcas = r.propuestas.map { p ->
            CheckBox(this).apply {
                isChecked = true
                text = "${p.archivo.name}\n➜ ${p.nuevoNombre}\n(${p.deDonde})"
                setTextColor(TEXTO)
                tam(16f)
                setPadding(dp(6), dp(10), 0, dp(10))
            }.also { caja.addView(it) }
        }
        val scroll = ScrollView(this).apply { addView(caja) }
        AlertDialog.Builder(this, TEMA_DIALOGO)
            .setTitle("🎵 Nombres encontrados: ${r.propuestas.size}")
            .setView(scroll)
            .setPositiveButton("Cambiar nombres") { _, _ ->
                aplicarNombres(r.propuestas.filterIndexed { i, _ -> marcas[i].isChecked })
            }
            .setNegativeButton("Cancelar", null)
            .show().agrandar()
    }

    private fun aplicarNombres(lista: List<Reconocer.Propuesta>) {
        if (lista.isEmpty()) return
        val cambios = ArrayList<Pair<String, String>>()
        var fallos = 0
        for (p in lista) {
            val destino = File(p.archivo.parentFile, p.nuevoNombre)
            if (!destino.exists() && p.archivo.renameTo(destino)) cambios.add(p.archivo.path to destino.path)
            else fallos++
        }
        Datos.registrarRenombrados(cambios)
        val mapa = cambios.associate { File(it.first) to File(it.second) }
        (actual as? Vista.Lista)?.let { v -> v.resultado = v.resultado?.map { mapa[it] ?: it } }
        escanear(cambios.flatMap { listOf(it.first, it.second) })
        seleccion.clear()
        refrescar()
        aviso(
            "✅ Se cambió el nombre de ${cambios.size} canci${if (cambios.size == 1) "ón" else "ones"}." +
                (if (fallos > 0) "\n⚠️ $fallos no se pudieron cambiar." else "") +
                "\n\nSi quiere volver a los nombres anteriores: ⋮ → ↩️ Deshacer el último cambio de nombres de canciones."
        )
    }

    private fun deshacerRenombrado() {
        val (fecha, cambios) = Datos.ultimoLote() ?: return
        confirmar(
            "¿Volver a poner el nombre anterior a ${cambios.size} canci${if (cambios.size == 1) "ón" else "ones"} (cambiadas el ${Tipos.fecha(fecha)})?",
            "Deshacer"
        ) {
            val rutas = ArrayList<String>()
            var hechos = 0
            val mapa = HashMap<File, File>()
            for ((de, a) in cambios) {
                val nuevo = File(a)
                val viejo = File(de)
                if (nuevo.exists() && !viejo.exists() && nuevo.renameTo(viejo)) {
                    hechos++
                    rutas.add(a); rutas.add(de)
                    mapa[nuevo] = viejo
                }
            }
            Datos.quitarUltimoLote()
            (actual as? Vista.Lista)?.let { v -> v.resultado = v.resultado?.map { mapa[it] ?: it } }
            escanear(rutas)
            refrescar()
            aviso("↩️ Se devolvió el nombre anterior a $hechos canci${if (hechos == 1) "ón" else "ones"}." +
                if (hechos < cambios.size) "\n${cambios.size - hechos} ya no estaban o se habían movido." else "")
        }
    }

    private fun cambiarClave(despues: (() -> Unit)? = null) {
        val actualClave = Datos.claveAcoustid(this)
        if (despues != null) toast("Para reconocer canciones por el sonido, pegue la clave de AcoustID de la app Archivos JAT.")
        pedirTexto("Clave de AcoustID", actualClave, "Guardar", actualClave.length) { nueva ->
            Datos.setClaveAcoustid(this, nueva)
            if (nueva.isNotBlank()) {
                toast("Clave guardada.")
                despues?.invoke()
            }
        }
    }

    private fun irInicio() {
        guardarPosicion()
        seleccion.clear()
        while (pila.size > 1) pila.removeAt(pila.lastIndex)
        mostrar()
    }

    private fun nuevaCarpeta(dir: File) {
        pedirTexto("Nueva carpeta", "Nueva carpeta", "Crear", "Nueva carpeta".length) { nombre ->
            when {
                nombre.isEmpty() -> { }
                nombre.contains("/") -> aviso("El nombre no puede llevar \"/\".")
                File(dir, nombre).exists() -> aviso("Ya existe \"$nombre\" aquí.")
                File(dir, nombre).mkdirs() -> refrescar()
                else -> aviso("No se pudo crear la carpeta.")
            }
        }
    }

    private fun elegirOrden() {
        val actualOrden = Datos.orden(this)
        val nombres = listOf("🔤  Nombre (A-Z)", "🕒  Fecha (lo más nuevo primero)", "🐘  Tamaño (lo más grande primero)", "🏷️  Tipo de archivo")
        elegir("Ordenar por", nombres.mapIndexed { i, n ->
            (if (i == actualOrden) "$n  ✔" else n) to {
                Datos.setOrden(this, i)
                posiciones.remove(clave(actual))
                refrescar()
            }
        })
    }

    private fun elegirLetra() {
        val tamanos = listOf(1.0f to "Normal", 1.15f to "Grande", 1.3f to "Más grande", 1.5f to "Muy grande", 1.7f to "Enorme")
        elegir("Tamaño de letra", tamanos.map { (v, n) ->
            (if (kotlin.math.abs(v - letra) < 0.01f) "$n  ✔" else n) to {
                letra = v
                Datos.setLetra(this, v)
                guardarPosicion()
                construirPantalla()
                mostrar()
            }
        })
    }

    private fun pedirBusqueda() {
        val v = actual
        val bases: List<File>
        val donde: String
        if (v is Vista.Carpeta) {
            bases = listOf(v.dir)
            donde = "en \"${nombreVisible(v.dir)}\" y sus carpetas"
        } else {
            bases = volumenes().map { it.second }
            donde = "en todo el teléfono"
        }
        pedirTexto("🔍 Buscar $donde", "", "Buscar", 0) { q ->
            if (q.isNotEmpty()) {
                val ocultos = Datos.ocultos(this)
                ir(Vista.Lista("🔍 \"$q\"", true) { Operaciones.buscar(bases, q, ocultos) })
            }
        }
    }

    /** Tocar la ruta: saltar a una carpeta de más arriba. */
    private fun saltarRuta() {
        val v = actual as? Vista.Carpeta ?: return
        val raiz = volumenes().map { it.second }.firstOrNull { Operaciones.dentroDe(v.dir, it) } ?: return
        val cadena = ArrayList<File>()
        var d: File? = v.dir
        while (d != null) {
            cadena.add(d)
            if (d.path == raiz.path) break
            d = d.parentFile
        }
        cadena.reverse()
        elegir("Ir a…", cadena.mapIndexed { i, dir ->
            ("   ".repeat(i) + "📁  " + nombreVisible(dir)) to { saltarA(dir) }
        })
    }

    private fun saltarA(destino: File) {
        guardarPosicion()
        seleccion.clear()
        while (pila.size > 1) {
            val top = pila.last()
            if (top is Vista.Carpeta && top.dir.path != destino.path && Operaciones.dentroDe(top.dir, destino)) {
                pila.removeAt(pila.lastIndex)
            } else break
        }
        val top = pila.last()
        if (!(top is Vista.Carpeta && top.dir.path == destino.path)) pila.add(Vista.Carpeta(destino))
        mostrar()
    }
}
