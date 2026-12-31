# Motion NVR

*[Read in English](README.md)*

Un celular Android viejo que funciona como grabador por movimiento, las 24 horas, para una cámara Wi-Fi
barata, más una app Android para ver los clips. Sin suscripción y sin servidor: ffmpeg y bash en
[Termux](https://termux.dev/), Google Drive para guardar, Kotlin y Jetpack Compose para la app.

![Doce cuadros, uno por segundo, de un clip cortado por el grabador: cinco cuadros de la escena vacía y luego un bloque claro que la cruza](docs/images/demo-clip.png)

*Un clip cortado por el grabador real, un cuadro por segundo. La escena es sintética (aquí no se publica
ningún video de la casa). El movimiento solo se busca en el centro de la imagen, así que todo lo anterior a
t=23 es video de antes de la detección. Se reproduce con [`demo/run-demo.sh`](demo/run-demo.sh).*

## Por qué es más difícil de lo que parece

- **Lo más importante son los segundos previos, y cuando se detecta algo ya es tarde para empezar a
  grabar.** Por eso graba siempre, y el movimiento solo decide qué se conserva.
- **El celular no puede decodificar 2K todo el día.** Por eso graba un stream y vigila otro.
- **Las cámaras baratas fallan pareciendo sanas.** Responden al ping y aceptan conexiones, pero no mandan
  video. Preguntar "¿el proceso está vivo?" no sirve; hay que preguntar "¿produjo algo?".
- **No hay nadie para reiniciarlo.** Tiene que recuperarse solo de cortes de Wi-Fi, reinicios, una cámara
  colgada, un Drive lleno y un router que cambia las direcciones.

Todo eso se aprendió en producción. [**docs/INCIDENTS.md**](docs/INCIDENTS.md) (en inglés) cuenta once
fallas reales, con las teorías equivocadas incluidas, y es lo mejor para leer después de esta página.

## Cómo funciona

```mermaid
flowchart LR
  cam["Cámara Wi-Fi<br/>(RTSP)"]
  subgraph phone["Celular viejo, Termux"]
    seg["Segmentador<br/>copia sin recodificar"]
    ring[("Buffer circular<br/>últimos ~5 min")]
    det["Detector<br/>diferencia de cuadros"]
    keep["Keeper<br/>corta y ajusta los clips"]
    sync["cloud-sync<br/>cola de subida, retención"]
    dog["Watchdog"]
  end
  drive[("Google Drive")]
  app["App Android"]
  cam -->|"stream 2K"| seg --> ring --> keep
  cam -->|"stream 360p"| det -->|"ventanas de movimiento"| keep
  ring -.->|"respaldo si se cae<br/>el stream 360p"| det
  keep -->|"mp4 + jpg + métricas"| sync --> drive --> app
  cam -.->|"en vivo, directo"| app
  dog -.->|"reinicia lo que deja<br/>de producir"| seg & det & sync
```

- **Pre-roll con un buffer circular.** El stream 2K se copia a disco todo el tiempo, en segmentos cortos
  que se borran a los cinco minutos si ningún movimiento los reclama.
- **Detección en el stream secundario.** El movimiento es la diferencia entre cuadros en una zona del
  stream de 360p: cerca de un quinto de la CPU que costaría en 2K (medido en el celular).
- **Los clips terminan cuando termina el movimiento.** Cada clip se analiza sobre el video 2K y se corta
  2,5 s después del último movimiento real. Si la cámara se cayó en la mitad, salen dos clips y no uno con
  un salto.
- **Escritura atómica.** Los clips y miniaturas se escriben como `.part` y luego se renombran, así que
  nunca se sube un archivo a medias. Una cola sube primero lo que terminó primero, y unas revisiones
  periódicas recogen lo que se haya escapado.
- **Se repara solo.** El watchdog revive las sesiones muertas y al detector ciego, con esperas crecientes y
  un límite de intentos. Si el stream de 360p sigue caído, el movimiento se busca en el buffer. A una
  cámara que cambió de dirección la encuentra por sus credenciales RTSP, y a una colgada le puede cortar la
  corriente con un enchufe inteligente. Si es el celular el que se cae del Wi-Fi, enciende su propia pantalla para que
  Android se vuelva a conectar.
- **Reconocimiento en el celular donde se ven los clips.** Un modelo TFLite pequeño etiqueta cada clip:
  persona, vehículo, animal o nada. Filtra lo que se muestra y se avisa, nunca lo que se graba, y si falta
  el modelo pasan todas las alertas.

Las razones de cada decisión están en [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) (en inglés).

## La app

- Clips por día, con miniaturas, intensidad del movimiento, favoritos, copias sin conexión y filtros por
  cámara o "solo personas"
- Vista en vivo directa de las cámaras, en cuadrícula cuando hay varias
- Pantalla de salud: qué estaba grabando, detectando y subiendo, y cuándo no, desde 1 hora hasta 30 días
- Alertas con foto, que se pueden silenciar mientras estás en casa, y otras aparte cuando algo falla
- Widget para la pantalla de inicio; español e inglés

## Pruébalo sin cámara

Esto corre el grabador, sin modificar, contra una cámara RTSP sintética en tu computador. Necesitas bash,
ffmpeg y [MediaMTX](https://github.com/bluenviron/mediamtx/releases) (probado con v1.23.0); solo escucha en
`127.0.0.1`.

```bash
MEDIAMTX=/ruta/a/mediamtx bash demo/run-demo.sh 75     # en Windows, Git Bash es más lento: usa 100
```

```
06:29:38 ▶ detector connected (ch1)
06:29:44 ✅ recording (fresh segments)
06:29:56 ►► motion (event open)
06:30:04 ■■ event closed (1798007396..1798007400); the keeper will preserve its segments
06:30:12 📊 mt_20261223_062952_demo.mp4 dur=12.000000s yavg_max=36.728 motion_frames=13 -> gallery
```

## Instalación real

**Grabador**, en el celular, dentro de Termux. En [termux/README.md](termux/README.md) (en inglés) están
todos los pasos, incluido cómo hacer que sobreviva a los reinicios:

```bash
pkg install -y ffmpeg tmux openssh grep rclone python
git clone https://github.com/santig005/motion-nvr && cd motion-nvr/termux
cp cam.env.example ~/cam1.env      # edítalo: dirección RTSP, usuario y contraseña de tu cámara
cp *.sh camera-locate.py wifi-nudge.jar ~/ && chmod +x ~/*.sh
termux-setup-storage
rclone config                      # crea un remoto de Google Drive llamado "gdrive"
~/boot-start-cam.sh                # arranca el watchdog, que arranca todo lo demás
```

**App.** Abre [`consumer-app/`](consumer-app/) en Android Studio. Necesita tu propio cliente OAuth de
Google; los pasos están en [consumer-app/README.md](consumer-app/README.md) (en inglés).

**Frigate** (opcional). En [`frigate/`](frigate/) hay una configuración inicial, por si tienes un
computador siempre encendido y quieres detección de objetos en tiempo real.

## Pruebas

```bash
bash termux/tests/run-tests.sh          # límites de los clips, cámara colgada, cuentas de salud
bash termux/tests/test-watchdog.sh      # escalera de recuperación
bash termux/tests/test-cloud-sync.sh    # cola de subida y registros
python3 termux/tests/test-camera-locate.py
python3 termux/tests/test-camera-power.py
python3 termux/tests/test-phone-power.py
bash termux/tests/mutation-check.sh     # reintroduce 51 errores ya corregidos, uno por uno; las pruebas deben detectarlos
```

No necesitan cámara, celular ni red: son 325 verificaciones. El [CI](.github/workflows/ci.yml) las corre en
cada push, junto con la demo de arriba, la compilación de la app y 65 pruebas de JVM.

## Limitaciones

- El grabador tiene que estar en la misma red que la cámara, y conviene dejar el celular conectado.
- Movimiento significa píxeles que cambian. Las sombras, los insectos y la lluvia también generan clips; las
  etiquetas esconden ese ruido pero no lo eliminan, y su precisión no se ha medido.
- Los avisos de clips nuevos salen de una consulta cada 15 minutos más o menos, no de una notificación push.
- Un celular de gama de entrada aguanta unas dos cámaras.
- Se construyó y se usa con un solo modelo de cámara (FAMVIVA, plataforma AJCloud). Debería funcionar con
  cualquiera que tenga un stream RTSP principal y uno secundario, pero solo se ha probado con esa.
- La app pide permiso de lectura sobre todo el Drive, porque los clips los sube otro programa.

## Repositorio

```
termux/         el grabador: bash, ffmpeg y algunos scripts de Python, con sus pruebas
consumer-app/   la app Android (Kotlin, Compose, Media3)
demo/           el grabador contra una cámara sintética
docs/           arquitectura, incidentes, roadmap y planes de diseño
frigate/        configuración opcional de Frigate
```

## Licencia

[MIT](LICENSE)
