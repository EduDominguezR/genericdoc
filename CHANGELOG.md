# Registro de cambios (Changelog)

Todas las novedades relevantes de **GenericDoc** se documentan en este archivo. El contenido de cada sección `## <versión>` se utiliza como cuerpo de la Release en GitHub y se muestra a los usuarios en el diálogo de actualización dentro de la app.

## 1.0
Fecha: 2026-12-18

### Novedades iniciales
- **Escaneo de documentos:** detección automática de bordes y corrección de perspectiva con OpenCV, avisos de calidad en tiempo real (poca luz, sombras, desenfoque), recorte manual de cuatro esquinas, rotación, brillo, contraste, filtros (Original, Mejorado, Grises y Blanco y negro), firma y marca de agua.
- **OCR sin conexión:** reconocimiento de texto local en español e inglés (`eng` y `spa` incluidos en la app) para crear PDFs buscables (A4, A5, Carta, Legal) y buscar dentro de la Biblioteca.
- **12 herramientas PDF integradas:** PDF a imágenes, PDF a imagen larga, unir, extraer, reordenar, comprimir, proteger con contraseña, firmar, marca de agua y exportación básica a Word (`.docx`), PowerPoint (`.pptx`) y Excel (`.xlsx`).
- **Visor de documentos guardados:** apertura y lectura interna de documentos escaneados y PDFs generados desde herramientas, con copia interna para compartir y editar de forma fiable.
- **Edición de documentos y PDFs guardados:** agregar páginas (escaneo, galería u otro PDF con selección de rangos), borrar, reordenar, duplicar y rotar páginas sin sobrescribir hasta guardar.
- **Modo Offline/Online unificado:** aplicación única (`com.genericdoc.app`) que funciona sin conexión por defecto. Todas las peticiones salientes pasan por `NetworkGate` y requieren activar Modo Online; las actualizaciones desde GitHub Releases verifican SHA-256, nombre de paquete, firma (con soporte de múltiples firmantes y rotación de claves en API 28+) y `versionCode` superior.
- **Información de versión en Ajustes:** muestra la versión instalada (`versionName` y `versionCode`) y el modo activo (Offline/Online) sin realizar peticiones de red.
