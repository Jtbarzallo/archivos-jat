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

## Pendiente / ideas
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
