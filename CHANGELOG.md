# Registro de cambios (Changelog)

Todas las novedades relevantes de **GenericDoc** se documentan en este archivo. El contenido de cada sección `## <versión>` se utiliza como cuerpo de la Release en GitHub y se muestra a los usuarios en el diálogo de actualización dentro de la app.

## 1.0
Fecha: 2026-12-18

### Novedades iniciales
- **Escaneo y mejora de documentos en dispositivo:** detección automática de bordes y corrección de perspectiva con OpenCV, avisos de calidad en tiempo real (poca luz, sombras, desenfoque), recorte manual de cuatro esquinas, rotación, brillo, contraste, firma y marca de agua.
- **Filtros mejorados al estilo escáner (`ScanEnhancer`):** tira horizontal de miniaturas con vista previa en vivo (`Original`, `Color mágico`, `Gris limpio`, `Documento B/N`, `Mejorado Plus`, `Sin sombras`, `Recibo`, `Lápiz/pizarra` y `Color vivo`), balance de blancos, eliminación de sombras, CLAHE, control de **Intensidad (0–100 %)** y botón **Aplicar a todas las páginas**.
- **Ajuste automático y edición manual no destructiva (`AutoAdjust`):** detección de bordes en tres niveles (Canny, umbral adaptativo y Canny suave con cierre morfológico) con respaldo seguro de imagen completa, aviso no bloqueante de documento cortado con botón **Repetir**, enderezado fino (`deskew`), elección automática conservadora de filtro, interruptor rápido en cámara y Ajustes (activo por defecto) y filtro predeterminado configurable. El editor conserva el original intacto e incorpora lupa de precisión al arrastrar esquinas, **Ajuste automático**, **Restaurar original**, **Detectar de nuevo**, rotación izquierda/derecha, volteo horizontal y controles de **Brillo**, **Contraste** y **Nitidez**.
- **OCR sin conexión:** reconocimiento de texto local en español e inglés (`eng` y `spa` incluidos en la app) para crear PDFs buscables (A4, A5, Carta, Legal) y buscar dentro de la Biblioteca.
- **12 herramientas PDF integradas:** PDF a imágenes, PDF a imagen larga, unir, extraer, reordenar, comprimir, proteger con contraseña, firmar, marca de agua y exportación básica a Word (`.docx`), PowerPoint (`.pptx`) y Excel (`.xlsx`).
- **Visor y edición de documentos guardados:** lectura interna, agregar páginas (escaneo, galería u otro PDF con selección de rangos), borrar, reordenar, duplicar y rotar páginas sin sobrescribir hasta guardar.
- **Actualizaciones manuales con detección de red:** GenericDoc funciona sin conexión. Solo usa Internet, cuando tú lo pides desde *Ajustes → Acerca de y actualizaciones*, para buscar e instalar actualizaciones desde GitHub Releases (con aviso previo en datos móviles, cancelación limpia si se pierde la red y verificación de SHA-256, paquete, firma y `versionCode` superior).
- **Sin modos ni servidores externos:** se eliminaron el selector Offline/Online y «Mejorar en línea»; toda la mejora de imagen se realiza localmente en el teléfono.
- **Mantenimiento, calidad y diagnóstico local:**
  - Registro local rotativo de errores (`AppLog`, máx. 200 KB y 30 eventos, con saneamiento de rutas, URIs y nombres de archivo), tarjeta **Informe de errores** en Ajustes (copiar, compartir y borrar) y mensajes amigables con botón **Copiar detalles** en herramientas PDF.
  - Corrección del acceso a PDFs de la biblioteca desde todas las herramientas PDF (`pdftools_inputs` en `file_paths.xml` y limpieza automática de caché temporal).
  - Mejoras de accesibilidad: semántica de selección en miniaturas/tarjetas, etiquetas no duplicadas, descripciones para áreas de firma y adaptación de botones a escala de fuente del 200 %.
  - Reglas R8 más estrictas para OpenCV, PdfBox, Room, DataStore y CameraX (con las reglas amplias originales comentadas como respaldo), perfil base inicial (`baseline-prof.txt` + `profileinstaller`) para arranque más rápido y flujo manual para compilar OpenCV reducido (`core,imgproc`, documentado en `docs/OPENCV_SLIM.md`).
  - Workflows de GitHub Actions actualizados a versiones mayores estables, `lintDebug` integrado en CI/Release y Dependabot semanal para Gradle y Actions.

