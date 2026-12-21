# OpenCV Slim (`core` + `imgproc`)

GenericDoc solo usa dos módulos de OpenCV (`core` e `imgproc`) más las utilidades Android (`OpenCVLoader` y `Utils`):

| Archivo | Paquetes `org.opencv.*` usados |
| --- | --- |
| `vision/VisionEngine.kt` | `android` (`OpenCVLoader`, `Utils`), `core` (`Core`, `CvType`, `Mat`, `MatOfDouble`, `MatOfPoint2f`, `Point`, `Size`), `imgproc` (`Imgproc`) |
| `vision/ScanEnhancer.kt` | `android` (`Utils`), `core` (`Core`, `CvType`, `Mat`, `Scalar`, `Size`), `imgproc` (`Imgproc`) |
| `vision/VisionOpenCvOps.kt` | `core` (`Core`, `CvType`, `Mat`, `MatOfDouble`, `MatOfPoint`, `MatOfPoint2f`, `Point`, `Rect`, `Scalar`, `Size`), `imgproc` (`Imgproc`) |

No se usa ningún otro módulo (`calib3d`, `dnn`, `features2d`, `flann`, `ml`, `objdetect`, `photo`, `stitching`, `video`, `videoio`, `imgcodecs`, `highgui`).

El AAR oficial `org.opencv:opencv:4.14.0` incluye todos esos módulos y ABIs innecesarias para las APK finales (`x86`/`x86_64`). Compilar un AAR reducido solo con `core,imgproc` (y sus bindings `java`) para `armeabi-v7a` y `arm64-v8a` reduce drásticamente el peso nativo.

## 1. Ejecutar el workflow manual

1. En GitHub, abre la pestaña **Actions**.
2. Selecciona **Build OpenCV Slim (AAR)** (`.github/workflows/build-opencv-slim.yml`).
3. Pulsa **Run workflow**.
4. Deja `opencv_version` en `4.14.0` (debe coincidir con `opencv = "4.14.0"` en `gradle/libs.versions.toml`).
5. Espera a que termine (puede tardar entre 20 y 45 minutos en el runner).

## 2. Descargar y verificar el artefacto

El workflow sube:
- `opencv-slim.aar`
- `opencv-slim-4.14.0.zip`
- `SHA256SUMS.txt`

Verifica la integridad antes de usarlo:

```bash
sha256sum -c SHA256SUMS.txt
```

## 3. Activar el AAR reducido en el proyecto

`app/build.gradle.kts` ya incluye un interruptor condicional:

```kotlin
val slimOpenCvAar = file("libs/opencv-slim.aar")
if (slimOpenCvAar.exists()) {
  implementation(files(slimOpenCvAar))
} else {
  implementation(libs.opencv)
}
```

Para activarlo:

1. Copia el archivo descargado en `app/libs/opencv-slim.aar`.
2. Ejecuta `./gradlew :app:testDebugUnitTest` y `./gradlew :app:lintDebug`.
3. Prueba en un dispositivo real `arm64-v8a` (y si es posible `armeabi-v7a`) el escaneo, la detección de bordes, los filtros de imagen y el recorte de perspectiva.
4. Si necesitas volver al artefacto oficial de Maven, borra `app/libs/opencv-slim.aar`.

No es necesario cambiar código Kotlin ni eliminar `libs.opencv` de `gradle/libs.versions.toml`.
