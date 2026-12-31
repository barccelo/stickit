# Stickit

Aplicación Android nativa de biblioteca personal de stickers para Samsung S25 Ultra.

## Funcionalidades

- **Creación rápida:** imágenes, vídeos, GIF y WebP estáticos o animados.
- **Importar desde WhatsApp:** al pulsar **Compartir → Stickit**, aparece un diálogo transparente sobre WhatsApp; al guardar se cierra sin abrir la biblioteca. También admite varios archivos y ZIP a través de «Compartir».
- **Paquetes descargados/exportados:** importación de archivos ZIP con WebP/GIF/PNG o carpetas seleccionadas desde el explorador de Android; se pueden renombrar y organizar los paquetes.
- **Biblioteca inteligente:** etiquetas únicas para palabras y emojis, con selección de emojis desde el mismo editor, búsqueda por nombres, etiquetas y paquetes, favoritos y recientes. Los emojis existentes se migran a etiquetas automáticamente.
- **Administración de paquetes:** crear, renombrar y ordenar paquetes, eliminar solo el paquete (moviendo los stickers a General) o eliminar también sus stickers.
- **Selección múltiple:** pulsación prolongada sobre cualquier sticker; editar etiquetas, mover de paquete, marcar favoritos o eliminar varios.
- **Edición visual:** editor a pantalla completa, transparencia con cuadrícula, recorte libre o 1:1, texto, giro, espejo y deshacer. Se aplica a los fotogramas del GIF.
- **Selector flotante:** activar/desactivar en Ajustes; se puede ocultar manteniendo pulsada la burbuja o desde su propia notificación. Al entrar en aplicaciones recientes, el servicio de accesibilidad opcional lo minimiza; el asa superior controla la altura y el botón de crear abre la importación rápida. Una pulsación prolongada sobre un sticker (en el selector STK o en sugerencias) ofrece **Editar etiquetas**, que abre una ficha translúcida para cambiar nombre, etiquetas y emojis, paquete y favoritos sin entrar en la biblioteca completa; también mantiene Compartir GIF y Copiar GIF.
- **Tema oscuro:** automático según el sistema, claro u oscuro, incluido el selector flotante.
- **Respaldo local:** **Ajustes → Guardar respaldo** crea un ZIP con imágenes, GIF y originales retenidos, etiquetas, paquetes, favoritos e historial. **Restaurar respaldo** agrega los stickers faltantes y no borra la biblioteca actual.
- **Uso en WhatsApp:** tocar para copiar como `image/gif` y pegar en una conversación. WhatsApp decide si ofrece enviarlo como GIF o sticker.

### Limitaciones de WhatsApp

Al pulsar **Compartir paquete** dentro de WhatsApp, la aplicación suele enviar un enlace al paquete, **no un ZIP descargable**. Stickit identifica el enlace y permite abrirlo en WhatsApp, pero no puede extraer sus stickers por una API pública de WhatsApp. Si Compartir entrega un ZIP real, Stickit lo detecta y lo importa directamente.

El acceso a **todos los paquetes instalados dentro de WhatsApp** no está disponible para aplicaciones ajenas debido al almacenamiento privado de Android. Stickit únicamente importa contenidos que el usuario comparte directamente, carpetas a las que concede acceso o archivos ZIP exportados/descargados. No lee ni modifica la base de datos privada de WhatsApp.

El formato de portapapeles GIF está sujeto al comportamiento de WhatsApp; la vista previa y la opción «enviar como sticker» pueden variar entre sus versiones. Por compatibilidad, la conversión de animaciones utiliza temporalmente un fragmento máximo de 2,4 segundos y aproximadamente 25 fotogramas por segundo. Se conserva una copia del archivo GIF o WebP original cuando la importación lo permite.

## Selector al escribir y sugerencias

- **Atajos:** abre **Ajustes → Atajos y sugerencias**. Puedes crear varios (por defecto `STK`). En una conversación de WhatsApp, escribir uno de esos códigos al final de una palabra abrirá Stickit.
- **Permiso explícito:** en ese mismo apartado, selecciona **Habilitar atajos en Android**. Luego activa el servicio de accesibilidad **Stickit** en los ajustes del teléfono. No se activa sin tu autorización.
- **Alcance restringido:** Stickit solo observa los cambios de texto de campos editables de WhatsApp y WhatsApp Business; ignora campos de contraseña. El análisis se hace en el dispositivo; no almacena los mensajes, palabras escritas ni pulsaciones.
- **Coincidencias:** escribir las primeras **tres o más letras** de un nombre o etiqueta muestra una barra con stickers relacionados. También aparecen los stickers asociados a un emoji cuando lo escribes. Las sugerencias se ocultan al tocar fuera de la barra; con Atrás se ocultan cuando el teclado se cierra o cambia la ventana de conversación. Esto no requiere que Stickit capture el foco de Gboard ni de WhatsApp.
- **Asociaciones:** abre **Editar sticker** para añadir palabras y emojis como etiquetas removibles; el botón ☺ permite elegir emojis. La barra de sugerencias utiliza esas mismas etiquetas. Al escoger una sugerencia por emoji, Stickit intenta borrar solo ese emoji si el cursor está al final del campo de WhatsApp.
- **Selector ajustable:** el panel tiene el ancho del teclado y una altura configurable en Ajustes (230–540 dp); también se amplía o reduce arrastrando su asa superior. La barra de sugerencias crece progresivamente con las miniaturas cuando una etiqueta tiene pocos stickers y ocupa el ancho disponible solo cuando se necesitan varias filas. Muestra hasta seis stickers por fila en teléfonos de anchura habitual; si existen más, aparece un indicador «1 de 2» (o el número de filas correspondiente), calculado a partir de los stickers disponibles y actualizado al desplazarse verticalmente. Puedes deslizar también sobre el propio indicador para cambiar de fila, o tocarlo para avanzar una página. Junto al indicador se mantiene el botón de ampliar más visible. Para comprobar la paginación, prueba etiquetas con 6, 7 y 12 stickers válidos: deben mostrar respectivamente una, dos y dos filas, y el contador debe responder a gestos realizados sobre los números sin desplazar el teclado de WhatsApp. Al ampliar muestra varias filas exclusivamente de esa misma etiqueta; no abre la biblioteca general. Se elimina el botón X porque Atrás y los toques exteriores cierran la barra. El tamaño de la fila compacta se ajusta exactamente, sin mostrar bordes de la siguiente fila. Prueba con etiquetas de uno, dos, seis y siete stickers: solo las de más de una fila deben mostrar el contador y el botón de ampliar. El asa lateral permite mover la barra verticalmente y recuerda su posición.
- **Para usar un sticker:** toca su imagen; Stickit copia el GIF y cierra el panel. Después pégalo en WhatsApp. No envía mensajes automáticamente y no borra los atajos que hayas escrito. En sugerencias por emoji intenta eliminar únicamente el emoji disparador.
- **Sin accesibilidad:** puedes seguir usando el selector flotante manual y la aplicación normalmente. El atajo y las sugerencias automáticas no funcionan sin el servicio opcional.

En algunos dispositivos Android, la instalación externa de una APK puede exigir habilitar antes **Permitir ajustes restringidos** desde la ficha de información de Stickit. Esto depende de la versión del sistema y de cómo se instaló la aplicación. El acceso es sensible: actívalo solo si comprendes el permiso de lectura de campos de texto que concede Android.

El respaldo ZIP ahora también contiene los atajos y ajustes de presentación, además de stickers, etiquetas, paquetes y favoritos. Los respaldos anteriores siguen siendo compatibles.

## Actualizaciones mediante Obtainium

Repositorio y fuente: `https://github.com/barccelo/stickit`.

[Añadir Stickit a Obtainium](https://apps.obtainium.imranr.dev/redirect?r=obtainium%3A%2F%2Fapp%2F%257B%2522id%2522%253A%2522com.barccelo.stickit%2522%252C%2522url%2522%253A%2522https%253A%252F%252Fgithub.com%252Fbarccelo%252Fstickit%2522%252C%2522author%2522%253A%2522barccelo%2522%252C%2522name%2522%253A%2522Stickit%2522%257D)

Los APK oficiales se publican en [GitHub Releases](https://github.com/barccelo/stickit/releases) con el mismo identificador permanente `com.barccelo.stickit`, `versionCode` creciente y la **misma firma digital**.

Las compilaciones de desarrollo están separadas (paquete `com.barccelo.stickit.debug`). No instalar APK debug encima de la app firmada para Obtainium.

La firma privada se gestiona mediante el secreto de GitHub Actions `STICKIT_SIGNING_BUNDLE`. **No publicar ni subir las claves al repositorio.**

## Tecnología

Kotlin, Jetpack Compose, SQLite, `ContentResolver`, Android `FileProvider`, GIF89a con paletas adaptativas, decodificación de WebP animado, ZIP para respaldos locales, Storage Access Framework para archivos/carpetas y servicio de selector flotante.

No se requiere cuenta ni servidor para crear, buscar, compartir o respaldar stickers.

## Validaciones

GitHub Actions compila el APK de desarrollo, ejecuta las pruebas del codificador GIF y verifica la firma del APK final antes de publicar una versión. La integración con la versión concreta de WhatsApp del dispositivo necesita pruebas reales en el S25 Ultra.

## Tamaño y compatibilidad

La APK de Obtainium es una compilación de producción con R8 y eliminación de recursos no usados. A partir de 0.4.0 solo incluye librerías nativas de **ARM64**, compatibles con el Galaxy S25 Ultra; otras arquitecturas Android pueden no ser compatibles. Las versiones anteriores sin optimización siguen disponibles en GitHub Releases.

## Creación desde el selector flotante

El botón **⊕** ofrece dos opciones en el propio selector: **Pegar imagen copiada**, leyendo los datos de imagen del portapapeles cuando Stickit pasa a primer plano, o **Elegir imagen, GIF o vídeo**, para utilizar el explorador de Android. Ambas utilizan el formulario habitual de etiquetas (incluidos emojis) y paquetes. Los enlaces de imagen copiados como texto no equivalen a datos de imagen: para esos sitios utiliza **Compartir con Stickit**.

## Importación WebP y temporización

Stickit ya no recorta silenciosamente los WebP animados a 2,4 segundos. Para conservar el ritmo, interpreta las marcas de tiempo de libwebp como el **fin de cada fotograma**, convierte sus intervalos a centésimas de segundo y agrupa únicamente los menores de 20 ms (la duración mínima estable en GIF). Los WebP de hasta 30 segundos se procesan completos; los mayores devuelven un error explícito en lugar de truncarse. Para recuperar un sticker WebP importado antes de esta corrección, abre **Editar sticker → Corregir animación WebP original**. Se conserva el nombre, las etiquetas y el paquete, pero se restaura la imagen original si había ediciones visuales.

## Corrección de importación WebP — 0.4.3

El decodificador nativo de WebP reutiliza el mismo objeto `Bitmap` al avanzar de fotograma. La versión anterior lo reciclaba indebidamente, impidiendo la importación de algunos stickers animados compartidos desde WhatsApp. La 0.4.3 conserva el fotograma bajo control del decodificador hasta liberar este, mantiene la duración original y proporciona el mensaje concreto si una conversión falla. Los stickers existentes no requieren migración.

## Stickit 0.5.0 — Ordenación, recorte y selección de imágenes

- **Orden persistente de stickers:** la biblioteca y el selector flotante comparten el orden elegido: más nuevos (predeterminado), nombre A–Z, utilizados recientemente, más utilizados o más antiguos. El selector permite cambiarlo desde la primera cápsula de filtros y la biblioteca desde el botón de ordenación.
- **Cierre natural del selector:** Atrás (también mediante el despachador moderno de Android) cierra la ventana; tocar fuera también la descarta. Se conserva el botón X.
- **Recorte real:** selecciona las esquinas o cualquiera de los cuatro lados para cambiar el área de recorte, o arrastra el centro para moverla. El editor muestra una cuadrícula de tercios, permite restablecer, girar, reflejar y añadir texto. La región seleccionada se recorta y se ajusta al cuadrado sin estirarla; se aplica a todos los fotogramas y respeta la cadencia del GIF.
- **Edición al importar:** para un sticker individual pegado, compartido o elegido desde la galería, la opción «Editar y recortar al guardar» viene marcada. Tras guardar se abre directamente el editor; se puede desmarcar para importar sin editar.
- **Aplicación de galería:** al seleccionar contenido se ofrece el diálogo nativo de aplicaciones capaces de proporcionar imágenes y vídeos (según las aplicaciones instaladas y las reglas del fabricante). También se mantiene una opción separada «Examinar archivos» desde el creador flotante.
- **Respaldo local:** preserva la preferencia de ordenación. Las versiones anteriores de los archivos ZIP siguen siendo compatibles.

No se modifica el conversor WebP/GIF que preserva la duración y velocidad de los stickers animados.

## Stickit 0.5.1 — Velocidad de GIF y WebP estabilizada

El conversor WebP ya no produce fotogramas con retardos de 20 ms que determinados reproductores de GIF pueden alargar artificialmente. Remuestrea la animación en intervalos de aproximadamente 40 ms (equivalentes a 25 FPS) o más, utilizando los tiempos acumulados originales para decidir qué fotograma mostrar. Mantiene la duración completa del sticker, con precisión de centésimas de segundo, y un límite máximo de 350 fotogramas de salida. Los fotogramas de origen de baja frecuencia se replican correctamente, evitando errores de importación.

El editor de recorte no vuelve a codificar si se pulsa Guardar sin cambios. Al aplicar una edición real, los GIF antiguos con retardos demasiado cortos también se normalizan a tiempos de reproducción seguros conservando la duración. Para corregir un sticker WebP importado con versiones anteriores, abre **Editar sticker → Corregir animación WebP original** (requiere que Stickit conserve el original). Las pruebas automatizadas comprueban las duraciones, los retardos codificados y la repetición de fotogramas.

## Stickit 0.5.2 — Comparación de reproducción real en WhatsApp

Los GIF pegados en WhatsApp no son stickers nativos WebP. A raíz de las diferencias entre la reproducción local y WhatsApp, se reemplaza la hipótesis de ajustar FPS por una comparación controlada sobre **el mismo archivo WebP original**.

- **Importación WebP nueva:** genera por defecto un GIF completo con un máximo de 60 fotogramas distintos; coalescea fotogramas repetidos y conserva la duración total del original, para reducir la carga del decodificador de GIF en WhatsApp.
- **Editar sticker → Comparar modos de reproducción:** selecciona «Completo · WhatsApp (60 cuadros)», «Completo · mayor fluidez» o «Referencia corta · 2,4 s». Solo el último modo recorta la animación, deliberadamente, para reproducir el caso que funcionaba antes. Los otros dos conservan la duración completa.
- **Datos comprobables:** el editor indica el número de cuadros, la duración y el peso del GIF guardado. Compara la reproducción del mismo sticker en WhatsApp tras cada modo; no se puede verificar desde pruebas locales cómo procesará GIFs el WhatsApp instalado en tu teléfono.
- **Sin perder el original:** Stickit mantiene el `.source.webp` intacto; cada modo reconstruye el GIF de forma atómica. Si no conserva el archivo original (p. ej. respaldos antiguos), la opción no estará disponible.

Las pruebas verifican duración completa, máximo de fotogramas, los tres perfiles, GIFs de fotogramas repetidos y demoras codificadas. No se considera resuelta la diferencia de reproducción en WhatsApp hasta probarla en un dispositivo; si solo la versión corta funciona, será necesario usar el formato nativo de stickers WebP en WhatsApp en vez del portapapeles GIF.

## Stickit 0.5.3 — Nueva conversión completa con ritmo de 2,4 s

La opción **Completo · ritmo de 2,4 s (nuevo)** aplica 40 milisegundos por fotograma hasta el final de la animación, como en la referencia corta comprobada en WhatsApp, pero sin recortarla. Los WebP con frecuencia superior a 25 FPS se remuestrean para evitar ralentizarlos. Se conserva el original, la reconstrucción es atómica y el nuevo perfil es el predeterminado de importación. Se mantienen los tres modos anteriores para comparar.

**Importante:** el resultado pegado está sujeto al procesamiento de GIF de WhatsApp y debe validarse en el teléfono. Si WhatsApp ralentiza incluso esta conversión completa, la siguiente solución es el soporte oficial de stickers WebP animados mediante paquetes, no recortar nuevamente la animación.

## Stickit 0.5.4 — Eliminar aceleración y ofrecer WebP animado nativo

Se revierte el modo experimental que imponía 40 ms a todos los fotogramas y provocaba aceleración. Nuevas importaciones y reconstrucciones de WebP usan la duración real y el modo de mayor fluidez (hasta 350 cuadros); el modo corto de 2,4 s permanece solo como referencia. Los GIF pegados siguen sujetos al reproductor de WhatsApp, que puede alterar animaciones completas.

**Nueva vía nativa:** en un sticker importado desde WebP animado, **Editar sticker → Añadir animados a WhatsApp** prepara una copia de los originales compatibles del mismo paquete (3–30, 512×512, hasta 500 KB y 10 s cada uno) sin modificar el ritmo. Utiliza el ContentProvider y la acción oficiales de WhatsApp para que el usuario confirme la incorporación del paquete en WhatsApp y envíe los stickers desde su selector nativo. No intenta usar el portapapeles GIF para estos envíos. Solo exporta WebP originales válidos; si hay menos de tres, explica por qué no puede formar el paquete. Los cambios hechos exclusivamente en el GIF no modifican el WebP original.

## Stickit 0.5.5 — Progreso, sugerencias, emoji y selector ampliable

- **Importación:** cuadro modal de progreso durante operaciones de biblioteca. Los archivos ZIP, carpetas e importaciones de medios múltiples muestran el número procesado sobre el total; otras operaciones mantienen una barra indeterminada mientras trabajan.
- **Disparadores:** el servicio de accesibilidad borra únicamente el atajo que acaba de invocar el selector, conservando el resto del mensaje. También borra el texto o emoji exacto que activó una sugerencia cuando se escoge el sticker, siempre que el cursor continúe al final de la entrada editable de WhatsApp.
- **Búsqueda:** se admiten etiquetas con varias palabras, coincidencias por cualquiera de sus palabras y por frase, y coincidencias exactas de nombres o etiquetas de una o dos letras (como «Eu»), sin sugerencias masivas por prefijo.
- **Editor:** Enter/Done confirma la etiqueta y mantiene el campo para seguir escribiendo. Selector visual de emojis con selección múltiple y campo de texto manual.
- **Selector flotante:** botón de ampliar/restaurar casi a pantalla completa y gesto hacia arriba en el asa para ampliar (hacia abajo para restaurar), conservando el tamaño compacto anterior. El evento de Inicio/Recientes cierra ambos selectores cuando la accesibilidad está activada; hay un receptor complementario del sistema.
- **Enviar:** mantener pulsado un sticker en el selector abre la hoja de compartir Android (GIF) y la ficha de edición incluye «Enviar GIF a una conversación…». El envío definitivo requiere la confirmación del usuario en la aplicación de destino y no garantiza formato de sticker nativo.
- **Compartir/importar desde terceros:** la actividad pasa a `singleTask` para reutilizar la instancia existente, en lugar de crear múltiples tarjetas en recientes.

## Stickit 0.5.6 — GIF completo con el ritmo de la referencia de 2,4 s

En **Editar sticker → Comparar modos de reproducción → Completo · ritmo de referencia (nuevo)** se aplica a cada ventana consecutiva de 2,4 segundos el **mismo algoritmo de 60 muestras** usado en la versión corta que el usuario comprobó que funcionaba mejor al pegar en WhatsApp. Cada ventana lee las marcas temporales originales del WebP; los fotogramas que cruzan límites de ventana se fusionan sin duplicarlos. La animación completa mantiene la duración original y puede producir más de 350 fotogramas (hasta unos 750 para 30 segundos a 25 FPS). No se impone una duración fija de 40 ms a cada fotograma original, evitando la aceleración de la versión 0.5.3.

La opción corta de 2,4 s y los dos modos completos anteriores se conservan sin modificar para comparar, y el predeterminado permanece como «Completo · mayor fluidez» hasta verificar cuál funciona mejor en WhatsApp. El GIF reconstruido reemplaza exclusivamente la copia derivada; el WebP original se conserva. La prueba automatizada valida la igualdad exacta del primer tramo con el modo corto, la duración total, entradas rápidas y lentas, fronteras entre tramos y los retrasos codificados en GIF. El pegado en WhatsApp requiere prueba real en el dispositivo: WhatsApp podría procesar los GIF largos de manera distinta.

## Stickit 0.5.7 — Alternativa nativa a los GIF lentos en WhatsApp

La reproducción lenta de GIF completos al pegarlos desde el portapapeles persiste incluso tras conservar la cadencia de la referencia corta (v0.5.6). No se cambian de nuevo los tiempos ni se oculta el recorte.

- **Sticker animado nativo:** mantén pulsado cualquier sticker en el selector de Stickit o en las sugerencias y elige «Añadir como sticker animado a WhatsApp». Se abre Stickit en primer plano, revisa en segundo plano los archivos `.source.webp` originales y prepara un paquete **Stickit · Animados** con stickers compatibles de **toda la biblioteca**, no solo del paquete donde estaba el seleccionado. El seleccionado siempre ocupa el primer lugar. El paquete tiene identificador estable para permitir su actualización.
- **Cumplimiento de WhatsApp:** conserva los WebP originales, sin reconvertir ni alterar los fotogramas; WhatsApp exige 512×512 px, máximo 500 KB, duración de hasta 10 s, al menos 8 ms por fotograma, y entre 3 y 30 stickers animados por paquete. Si el seleccionado no es válido o no hay tres archivos nativos compatibles en la biblioteca, se muestra el motivo.
- **Comparación de transporte:** desde el mismo menú de pulsación larga puede seleccionarse «Compartir GIF (otra vía)», que utiliza el menú de envío de Android en vez del portapapeles, o «Copiar GIF» como siempre. En WhatsApp, compartir GIF no equivale a enviar un sticker nativo.
- **Editor:** «Añadir como sticker animado a WhatsApp» también prepara el paquete común, en lugar de exigir tres stickers en el mismo paquete de Stickit. La importación, la biblioteca y los modos de GIF de versiones anteriores se preservan.

**Limitaciones:** no existe una API pública de WhatsApp para enviar de forma automática un sticker animado individual desde otra aplicación; se debe confirmar la incorporación del paquete y elegir después el sticker en el selector de WhatsApp. Este método evita la ruta problemática de GIF, pero el resultado dentro de WhatsApp requiere una prueba en el teléfono.

## Stickit 0.5.8 — GIF ligero completo, sin paquetes

El usuario confirmó que el GIF de 2,4 s se reproduce con velocidad correcta en WhatsApp pero los GIF completos siguen lentos; además, la integración de paquetes WebP nativos no funcionó en su dispositivo y no cumple el flujo deseado. Se elimina el acceso a paquetes nativos del selector y del editor. No se requiere crear paquetes: se conserva tocar para copiar y pegar en WhatsApp.

**Hipótesis técnica nueva:** el GIF actual almacena cada uno de sus cientos de fotogramas como una imagen de 256×256 px, con paleta individual, aun cuando buena parte del fotograma sea transparente. WhatsApp puede tener problemas al decodificar GIF largos/pesados. La nueva exportación reduce el trabajo por fotograma, **sin truncar la duración ni cambiar los tiempos codificados**.

- Nuevas importaciones WebP animadas generan por defecto «Completo · GIF ligero»: 160 px si dura ≤6 s, 144 px hasta 12 s y 128 px para duraciones superiores. «Completo · GIF ultraligero» es un experimento adicional con 112 o 96 px. Ambas usan el muestreo original de hasta 25 fps / fragmentos de 2,4 s, **sin recortar y sin multiplicar la velocidad**.
- El codificador GIF tiene modo opcional de cuadros rectangulares: calcula el rectángulo que contiene píxeles visibles y guarda solo esa área mediante GIF89a y disposal-to-background, conservando el tamaño lógico y la duración de toda la imagen. El encoder habitual no cambia y permite comparar.
- En **Editar sticker → Comparar modos** se encuentran los nuevos modos junto con las referencias anteriores. En **Ajustes → Animaciones para WhatsApp → Optimizar GIFs existentes** se pueden reconstruir todos los GIF basados en archivos `.source.webp` con un solo toque y barra de progreso. El WebP original y la base de datos no se alteran; cada GIF se sustituye atómicamente.
- Los tests comprueban que la codificación de rectángulos reduce bytes sin cambiar los delays, mantiene imágenes decodificables y soporta fotogramas transparentes. **El comportamiento en WhatsApp se debe comprobar en el dispositivo**; no hay garantía de que WhatsApp interprete animaciones de mayor duración de la misma forma que la corta.

## Stickit 0.5.9 — Edición, etiquetas breves, emojis y paquetes

- En la biblioteca, tocar la tarjeta abre el editor del sticker; una pulsación larga sigue permitiendo selección múltiple. En el selector flotante sobre WhatsApp se mantiene el toque para copiar.
- El detector de sugerencias acepta etiquetas de una o dos letras y signos de puntuación o símbolos (`?`, `!`, `-`, comillas y combinaciones). Las etiquetas cortas solo coinciden de forma exacta, nunca por un prefijo que produzca sugerencias irrelevantes.
- El selector de emojis utiliza AndroidX EmojiPickerView, con categorías completas, variantes y recientes; permite seleccionar varios emojis antes de guardarlos.
- Las cápsulas de paquetes presentan solo «General» y demás nombres, sin mostrar el prefijo «Paquete:».
- «Editar y recortar al guardar» está desactivado por defecto.
- La asignación de paquetes al importar, al editar individualmente y por lotes ofrece la lista de paquetes existentes; permite seguir escribiendo un paquete nuevo. En acciones por lotes, dejarlo vacío mantiene el paquete actual.

## Stickit 0.6.0 — Nuevo transporte H.264, sin perfiles de prueba GIF

La ruta de los GIF internos de WhatsApp utiliza vídeos MP4/H.264 con un indicador privado de bucle. Android no permite fijar `gifPlayback` mediante un `ACTION_SEND` público.

- Se eliminaron del editor todos los antiguos modos de prueba (ligero, ultraligero, 60 cuadros, alta fluidez, ritmo por tramos y referencia corta), así como la opción «Optimizar GIFs existentes». La copia habitual sigue generando un único GIF completo.
- En **Editar sticker** o mediante pulsación prolongada en el selector flotante, el botón **«Enviar animación como vídeo MP4»** genera localmente un vídeo H.264 Baseline, YUV420, 256×256, sin sonido y con **duración completa**, a partir de su WebP original. Utiliza MediaCodec y MediaMuxer de Android, sin FFmpeg ni servidores.
- El vídeo se comparte con Android. Si WhatsApp ofrece «GIF» en la vista previa, hay que activarlo allí. **No podemos garantizar que WhatsApp etiquete automáticamente el MP4 como GIF** desde una app externa. Este es un transporte realmente diferente del GIF pegado.
- La ruta de copia GIF sigue intacta y los stickers permanecen guardados. Los MP4 se generan bajo demanda y se eliminan al borrar el sticker. H.264 no admite alfa, por lo que las zonas transparentes tendrán fondo blanco.

### MP4 de GIFs originales

La conversión H.264 también acepta stickers importados directamente desde GIF (por ejemplo, una grabación de pantalla convertida a GIF) cuando Stickit conserva su archivo `.source.gif`. Se usan las duraciones originales de cada fotograma, en vez del GIF derivado que en versiones anteriores podía haber quedado recortado. El selector ofrece la acción MP4 tanto para WebP como para GIF originales.

### GIF importados sin recomprimir

Para un GIF animado que llega de la galería o de otra aplicación, Stickit **conserva el archivo GIF completo byte a byte** y guarda su copia `.source.gif`. Se elimina la pasada de normalización de GIF que anteriormente lo recortaba o cambiaba la reproducción. «Restaurar GIF original» recupera esa copia sin alterar la temporización. Esto no fuerza a WhatsApp a tratar GIFs externos como internos, pero sí impide que Stickit introduzca lentitud o recortes adicionales en el archivo original.

### Stickit 0.6.1 — Entrega final de la nueva ruta MP4

Esta versión incluye la importación de GIF sin recodificar, la exportación H.264 para fuentes WebP/GIF originales, la eliminación de todas las pruebas de velocidad y la corrección del recorte de vídeos. `0.6.1` sustituye a `0.6.0` para asegurar que Obtainium descargue el último código firmado, incluidas las mejoras incorporadas después de que comenzara la publicación de la primera versión.

## Stickit 0.6.2 — WebP animado original mediante teclado Android

**Cambio de arquitectura:** el teclado real usa `InputConnection.commitContent` para entregar contenido rico sin recodificación. El flujo de copia al portapapeles no es equivalente al de un teclado de GIFs como Gboard. Android solo permite llamar `commitContent` desde el teclado activo, por lo que la ventana flotante sola, mientras Gboard sea el IME, no puede hacer lo mismo.

- **Nuevo teclado Stickit opcional**, activable desde Ajustes → Envío directo desde teclado. No sustituye el teclado sin consentimiento. El panel incluye la biblioteca, búsqueda por etiquetas y nombres, favoritos y un control «Teclado» para volver al teclado anterior.
- En WhatsApp el teclado intenta primero entregar el **WebP animado original** `.source.webp` como `image/webp.wasticker` con `commitContent` y permiso temporal de lectura para WhatsApp; si lo rechaza, prueba entregar el GIF como `image/gif`. El envío WebP evita modificar velocidades, fotogramas y duración.
- Cuando **Stickit es el teclado activo**, un toque sobre el **selector flotante** aprovecha exactamente ese mismo `commitContent`, manteniendo la selección en un toque. Si Gboard sigue activo, el selector mantiene la copia GIF anterior, pues no puede acceder a la conexión privada de Gboard.
- Se retira de las interfaces «Enviar animación como vídeo MP4», ya que WhatsApp la trataba como vídeo y no resolvía el problema.
- Esta integración requiere **prueba en el dispositivo y WhatsApp**, porque `image/webp.wasticker` no es una API pública de WhatsApp y puede variar. No se solicitan permisos de red y el teclado no registra mensajes ni contraseñas.

## Stickit 0.6.3 — Cursor correcto y envío WebP sin sustituir Gboard

- **Atajos y etiquetas solo al final del mensaje**: la accesibilidad verifica `textSelectionStart == textSelectionEnd == text.length` antes de analizar STK, etiquetas o emojis. Nunca muestra sugerencias si el cursor está dentro de `¿...? `, dentro de otra palabra ni cuando hay selección. En los cambios de posición del cursor, se ocultan las sugerencias únicamente cuando el cursor está fuera del extremo derecho. Se mantiene la privacidad: no se guardan textos.
- **Ruta WebP sin cambiar teclado**: si Stickit no es el IME activo pero se abrió el panel flotante sobre WhatsApp, intenta abrir la acción individual `com.whatsapp.intent.action.SEND_STICKER` con el WebP original mediante FileProvider y permiso temporal. Requiere el WebP de 512×512 y ≤500 000 bytes; no hay conversión a GIF y no se instala ningún paquete. WhatsApp puede solicitar selección de conversación, y algunas versiones pueden rechazar esta acción no documentada. Para cualquier archivo no apto sigue disponible la copia GIF.
- **Flujo flotante**: pulsar un sticker usa `commitContent` si el teclado Stickit está activo, o intenta la acción individual anterior si Gboard está activo y hay un chat de WhatsApp reconocido. En el menú de pulsación prolongada también se puede elegir «Enviar WebP original a WhatsApp» explícitamente. La búsqueda STK y las sugerencias por etiquetas/emoji desembocan en el mismo selector.
- La pantalla de ajustes aclara que Gboard puede seguir activo y que el teclado Stickit es opcional.

## Stickit 0.6.4 — envío WebP en un toque con el teclado habitual

- Se sustituye la ruta fallida de compartir WebP mediante una actividad de WhatsApp: **ya no abre el selector de conversaciones**.
- La ventana flotante iniciada con STK o con sugerencias por etiquetas y emojis utiliza el servicio de accesibilidad que ya detecta los atajos para hacer un **traspaso instantáneo al teclado Stickit**, únicamente para llamar a `InputConnection.commitContent` con el **WebP original** y el tipo `image/webp.wasticker`. A continuación, devuelve el **teclado anterior exacto** (Gboard o Samsung Keyboard). El usuario no escribe en Stickit, no cambia el teclado predeterminado y no instala paquetes.
- El mecanismo está basado en las APIs públicas `AccessibilityService.SoftKeyboardController.switchToInputMethod` y `InputMethodService.switchInputMethod`, con un traspaso de un solo uso. Se oculta la interfaz del teclado intermedio mientras se envía el archivo.
- Requisitos: el servicio de accesibilidad de Stickit activo para STK, y el método de entrada Stickit **habilitado** en Android (solo una vez). Stickit no necesita estar seleccionado ni reemplazar a Gboard.
- Protección: solo se activa con un toque explícito en un sticker y cuando el chat actual es WhatsApp/WhatsApp Business. Un temporizador restaura el teclado anterior si WhatsApp pierde el foco o no concede la conexión; si no se puede usar, conserva la copia GIF existente. Ningún mensaje ni campo de escritura se almacena.
- Esta integración conserva el cursor corregido y requiere una verificación de uso real en el teléfono, especialmente que el cambio momentáneo sea imperceptible.

### Selector flotante con el chat detrás

El selector flotante es una ventana que puede tener el foco mientras el usuario busca un sticker. El servicio ahora examina las **ventanas interactivas visibles** para comprobar que WhatsApp sigue debajo del selector, sin exigir que el usuario haya escrito algo en los últimos cuatro segundos. Esto permite buscar stickers con calma y entregar el contenido a la misma conversación después de ocultar el panel. Se deshabilita el traspaso cuando el chat ya no está presente.

## Stickit 0.6.5 — GIF e imágenes estáticas con envío automático y menos parpadeo

- El puente de teclado ya no exige que el elemento tenga un WebP original. Todo GIF importado o imagen estática puede intentar enviarse con `commitContent` directamente al chat actual, sin intervención del portapapeles.
- La dependencia WebP existente también tiene `WebPAnimEncoder`. Se utiliza para preparar una copia `.send.webp` de 512×512 a partir de GIFs importados, manteniendo los originales intactos. Las imágenes estáticas y los GIF con dos cuadros idénticos se convierten a WebP estático. Las animaciones respetan la duración completa hasta el máximo de sticker de WhatsApp (10 s), las transparencias y el bucle. Se prueban tres niveles de compresión para ajustarse a 500 KB. Los elementos antiguos se preparan en segundo plano la primera vez que se envían.
- Los GIF más largos que 10 s o demasiado grandes para un sticker nunca se recortan: se intenta `image/gif` vía `commitContent`, que podría mostrar opciones de envío en WhatsApp. Si WhatsApp rechaza el contenido, persiste la copia GIF como recuperación.
- El teclado momentáneo mantiene la altura aproximada del teclado previo en vez de reducirse a 1 píxel, lo cual evita el salto abrupto de la pantalla. Se acorta el intervalo de restauración después del envío; Android aún puede redibujar el IME.
- Al borrar un sticker se eliminan las copias WebP temporales, no solo los GIF originales.

## Stickit 0.6.6 — transición de teclado cubierta sin capturas de pantalla

- **El parpadeo procede de Android**: alternar dos métodos de entrada implica cerrar y abrir superficies de teclado. Reducir la altura del IME no elimina el destello.
- Se añade una **capa visual congelada**: al tocar un sticker con el teclado habitual activo, se dibuja únicamente la vista propia del selector de Stickit en un bitmap efímero en memoria. Un overlay no interactivo mantiene exactamente ese último fotograma mientras se oculta el selector real y se cambia temporalmente Gboard → Stickit → Gboard para llamar a `commitContent`.
- La capa usa `FLAG_NOT_FOCUSABLE | FLAG_NOT_TOUCHABLE` y no captura el teclado, WhatsApp, conversaciones ni pantalla: cero permisos nuevos, cero archivos guardados. Se retira aproximadamente 280 ms después de que Android vuelve al teclado anterior (y también ante fallos o por temporizador).
- Se aplica tanto a STK como a sugerencias por etiquetas/emojis, preservando el envío automático ya comprobado. Los GIF importados siguen utilizando el WebP preparado en 0.6.5.
- Esto **oculta la transición detrás del panel congelado**, no impide a Android cambiar de IME. Según One UI, todavía podría haber un cambio visual al retirar la capa, pero no debería mostrarse el teclado intermedio parpadeando.

## Stickit 0.6.7 — reversión del parpadeo y reparación de importaciones nuevas

- **Se revierte de manera íntegra el experimento visual de la 0.6.6**: no hay capturas, bloque sólido, overlay congelado ni retención de panel al cambiar de Gboard al IME de Stickit. Se restaura exactamente el comportamiento de la 0.6.5 en selector, servicio de accesibilidad e IME. El parpadeo inherente al cambio de método de entrada continúa, sin cuadros gigantes.
- Se corrige el tratamiento de nuevos stickers: un WebP recibido de la galería o de terceros puede ser válido como imagen pero NO para la ruta privada `image/webp.wasticker` si mide distinto de 512×512 o excede 500 KB. Antes se aceptaba cualquier `.source.webp` sin validación; ahora un analizador de encabezado WebP comprueba dimensiones y tamaño antes de elegir la ruta directa.
- Cuando un WebP original es incompatible, Stickit conserva el original y crea un WebP de envío de 512×512 desde su GIF interno; los originales de WhatsApp compatibles permanecen intactos. Se valida también el encabezado de los archivos `.send.webp` ya existentes, y los malformados se regeneran.
- Los medios estáticos nuevos conservan un indicador `.still` independiente del GIF para generar un WebP realmente estático, sin depender de que dos fotogramas GIF idénticos se decodifiquen perfectamente. Al borrar la imagen o fallar la importación se elimina también ese indicador.
- Cinco pruebas unitarias nuevas para WebP extendido, con pérdida, sin pérdida, dimensiones incompatibles y encabezados dañados.
- Se conserva el envío automático al chat y la restauración del teclado habitual. Los GIF más largos que los límites de sticker de WhatsApp continúan enviándose mediante `commitContent(image/gif)` cuando WhatsApp lo admita; no se recortan.

- **Ajuste adicional:** WhatsApp distingue WebP estático (máximo 100 KB) de animado (máximo 500 KB); el analizador VP8X comprueba el indicador de animación. Se corrige el error previo que dejaba pasar imágenes estáticas de más de 100 KB y se añaden niveles de compresión para que puedan enviarse sin pasos manuales. Requisitos contrastados con la documentación oficial de WhatsApp.

## Stickit 0.6.41 — fidelidad de animaciones importadas

- Los GIF originales se previsualizan y, al compartir/copiar, se reutilizan sin recodificar. En WhatsApp el puente intenta primero entregar ese GIF original y conserva WebP como alternativa si el campo no lo acepta.
- Los WebP originales compatibles se entregan intactos. Si necesitan ajustarse al formato de sticker, se reconstruyen **desde sus fotogramas originales en color**, no desde el GIF intermedio de 256 px y paleta limitada.
- Para las copias de envío se intenta primero WebP sin pérdida y luego perfiles de alta calidad antes de bajar la calidad para cumplir el límite de tamaño. Los originales y las etiquetas no se modifican; las ediciones visuales siguen teniendo prioridad.
- Las cachés antiguas de originales se regeneran bajo demanda. Las ediciones y restauraciones invalidan solo la copia de envío, no el original. WhatsApp puede volver a procesar el contenido; la comparación final requiere probarlo en el teléfono.


## Stickit 0.6.42 — envío directo restaurado

- Al tocar un sticker en el selector, WhatsApp recibe únicamente WebP con el tipo de sticker. No se intenta enviar GIF como si fuera un sticker.
- La copia de envío usa el codificador compatible de 0.6.40 y un caché separado de las imágenes de alta fidelidad. Los originales y las etiquetas se conservan.
- Si WhatsApp rechaza el contenido o cambia el chat, se informa del fallo sin copiar nada al portapapeles. «Copiar GIF» sigue disponible como acción explícita.
- Pruebas JVM cubren que WhatsApp nunca cambie silenciosamente a GIF. El envío real requiere comprobarse en el teléfono.

## Stickit 0.6.43 — bordes y texto en animaciones

- Las animaciones importadas se prueban primero como WebP sin pérdida, sin mezclar fotogramas con pérdida. Se comprueba el contenido real de cada fotograma WebP y el límite de tamaño de WhatsApp.
- Si no cabe, se prueban perfiles de alta calidad con conversión de color más nítida. Se conserva el perfil compatible anterior como alternativa de envío nativo; no se usa el portapapeles.
- Los originales no se modifican. Las copias de envío antiguas se vuelven a evaluar al usarlas. WhatsApp puede volver a comprimirlas; el resultado final se comprueba en el dispositivo.

## Stickit 0.6.44 — envío de animaciones recientes

- El selector detecta el chat visible aunque el foco accesible esté en la ventana flotante y aún no se haya escrito un mensaje.
- Un WebP nativo válido se puede enviar inmediatamente sin esperar la optimización de bordes. Si falta, se prepara primero el perfil compatible en segundo plano.
- Las pulsaciones repetidas se agrupan; cambiar de sticker invalida la preparación anterior para no enviar un elemento equivocado. Los fallos indican si falta el chat, la accesibilidad, el teclado o el archivo.
- Se conserva el envío nativo sin copiar al portapapeles y se restaura el teclado anterior. Las pruebas cubren pulsaciones repetidas y selección nueva durante la preparación.
