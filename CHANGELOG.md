# Registro de cambios (Changelog)

Todas las novedades relevantes de **GenericDoc** se documentan en este archivo. El contenido de cada sección `## <versión>` se utiliza como cuerpo de la Release en GitHub y se muestra a los usuarios en el diálogo de actualización dentro de la app.

## 1.0
Fecha: 2026-12-18

### Novedades iniciales
- **Escaneo y mejora de documentos en dispositivo:** detección automática de bordes y corrección de perspectiva con OpenCV, avisos de calidad en tiempo real (poca luz, sombras, desenfoque), recorte manual de cuatro esquinas, rotación, brillo, contraste, firma y marca de agua.
- **Filtros mejorados al estilo escáner (`ScanEnhancer`):** tira horizontal de miniaturas con vista previa en vivo (`Original`, `Color mágico`, `Gris limpio` y `Documento B/N`), balance de blancos, eliminación de sombras, CLAHE, control de **Intensidad (0–100 %)** y botón **Aplicar a todas las páginas**.
- **OCR sin conexión:** reconocimiento de texto local en español e inglés (`eng` y `spa` incluidos en la app) para crear PDFs buscables (A4, A5, Carta, Legal) y buscar dentro de la Biblioteca.
- **12 herramientas PDF integradas:** PDF a imágenes, PDF a imagen larga, unir, extraer, reordenar, comprimir, proteger con contraseña, firmar, marca de agua y exportación básica a Word (`.docx`), PowerPoint (`.pptx`) y Excel (`.xlsx`).
- **Visor y edición de documentos guardados:** lectura interna, agregar páginas (escaneo, galería u otro PDF con selección de rangos), borrar, reordenar, duplicar y rotar páginas sin sobrescribir hasta guardar.
- **Actualizaciones manuales con detección de red:** GenericDoc funciona sin conexión. Solo usa Internet, cuando tú lo pides desde *Ajustes → Acerca de y actualizaciones*, para buscar e instalar actualizaciones desde GitHub Releases (con aviso previo en datos móviles, cancelación limpia si se pierde la red y verificación de SHA-256, paquete, firma y `versionCode` superior).
- **Sin modos ni servidores externos:** se eliminaron el selector Offline/Online y «Mejorar en línea»; toda la mejora de imagen se realiza localmente en el teléfono.
