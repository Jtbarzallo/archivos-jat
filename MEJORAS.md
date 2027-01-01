# Lista de mejoras — Archivos JAT

## Hecho
- [x] v1.0 (2026-11-21): administrador de archivos para el celular (Redmi Note 11).
      Inicio con espacio usado/libre (memoria interna y tarjeta SD), accesos rápidos
      (Descargas, Cámara, WhatsApp, Capturas, Documentos, Imágenes, Música, Películas, Telegram),
      búsqueda por tipo (imágenes, videos, audios, documentos, APK, comprimidos, más de 100 MB,
      últimos 7 días), favoritos, navegar carpetas con miniaturas de fotos/videos/APK,
      ordenar (nombre, fecha, tamaño, tipo), mostrar/esconder ocultos, buscar por nombre
      (sin importar tildes), seleccionar varios (mantener presionado), copiar, mover, enviar,
      cambiar nombre, nueva carpeta, detalles (tamaño de carpetas), abrir / abrir con…,
      instalar APK, Papelera JAT (recuperar, borrar para siempre, se vacía sola a los 30 días),
      letra grande ajustable (5 tamaños), nombres en negrita.
- [x] v1.1 (2026-11-22): 🎵 Poner nombre real a las canciones (pedido de Jorge: las canciones de
      Música › Telegram se llaman con números, ej. 1_4954083001697829653.mp3). Primero usa el título y
      artista guardados dentro del archivo; si no tiene, escucha hasta 2 minutos, saca la huella del
      sonido (Chromaprint, pasado a Java y comprobado contra las pruebas oficiales) y la busca en
      AcoustID. Muestra la lista "nombre viejo ➜ nombre nuevo" para confirmar antes de cambiar.
      Se usa en ⋮ de una carpeta ("Poner nombre real a las canciones de aquí") o seleccionando
      canciones → Más. Botón para deshacer el último cambio. La clave de AcoustID (app "Archivos JAT"
      en acoustid.org) la pega Jorge en la app la primera vez; no va en el código porque el repositorio
      es público. Se cambia en ⋮ → 🔑 Clave de AcoustID.

## Pendiente / ideas
- [ ] Escribir también el título y artista dentro del archivo (etiquetas) al reconocer la canción.
- [ ] Cuando AcoustID da varias canciones posibles, dejar elegir a mano.
- [ ] Comprimir y descomprimir .zip.
- [ ] Vista en cuadrícula para fotos.
- [ ] Limpieza: encontrar archivos duplicados.
- [ ] Gráfico de qué ocupa más espacio por carpeta.
- [ ] Acceso a la tarjeta SD para escribir (Android limita escribir en SD sin permiso especial).

## Bitácora
- 2026-11-21: Creación de la app (pedido de Jorge: "Crea un administrador de archivos para este teléfono").
  Respaldo (regla JAT): favoritos y ajustes en Descargas/ArchivosJAT/respaldo_archivos_jat.json,
  se recuperan solos al reinstalar. Lo borrado va a la carpeta PapeleraJAT (memoria interna)
  con su índice indice.json dentro, así sobrevive aunque se desinstale la app.
- 2026-11-22: v1.1 reconocer canciones y ponerles su nombre real "Artista - Título".
  Respaldo (regla JAT): cada cambio de nombre se guarda en Descargas/ArchivosJAT/canciones_renombradas.json
  (y una copia legible en canciones_renombradas.txt), así se puede deshacer aunque se reinstale la app.
  La clave de AcoustID también va en respaldo_archivos_jat.json.
- [x] 2026-11-30: pedido de Jorge: firma de autor **JanOceans** (olas verdes, "Jan" en verde) con "JAT – Jorge Andrés Toledo · Cuenca, Ecuador · mes y año de desarrollo" al pie de la pantalla. Fija abajo en la pantalla principal (Nov 2026).
- [x] 2026-11-30: pedido de Jorge: la firma JanOceans va dentro de una tarjeta blanca (letra oscura, "Jan" en verde), también en las apps de fondo oscuro.
- [x] 2027-01-01: ⬇ botón «Buscar actualización» con porcentaje de descarga. Pedido de Jorge
