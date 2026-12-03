# Biblioteca Victor — biblioteca con lectura en voz alta (estilo Speechify) y estudio bíblico (estilo Logos)

## Funciones estilo Logos (versión 3.0)
- **Biblia Reina-Valera 1909** incluida (dominio público): menú de abajo → Biblia. Tocá un versículo para
  resaltarlo, anotarlo, copiarlo o abrir la Guía de pasaje.
- **Biblia a la par** del libro (pantalla dividida): botón ✝ arriba mientras leés.
- **Citas bíblicas tocables**: en tus libros, «Romanos 8:28», «Ro 8.28», «1 Co 13:4-7»… aparecen subrayadas;
  tocalas y se abre la Biblia a la par en ese pasaje.
- **Resaltar y notas** con 5 colores en libros y en la Biblia. Menú de abajo → Notas: todo junto, por libro o
  por fecha, con buscador.
- **Guía de pasaje**: escribís un pasaje y te muestra el texto, todos los lugares de tus libros que lo citan
  y tus notas.
- **Estudio de palabra**: en la Biblia tocá una palabra (o el versículo → Estudio de las palabras) y ves la
  palabra original en hebreo o griego, cómo se pronuncia, su significado (diccionario Strong, con botón para
  traducirlo al español), cómo la traduce la RV1909 y todos los versículos donde aparece.
- **Planes de lectura** con aviso diario: Biblia en un año, NT en 90 días, Salmos y Proverbios en un mes,
  o uno de tus libros por partes.


- Al agregar un libro, **lee su índice** (los marcadores del PDF o la página «Índice»/«Contenido» impresa),
  separa cada título y lo guarda con el autor. Índice maestro → **Título**: todos los títulos de todos los
  libros de la A a la Z, ej. «Gracia (MacArthur)», «Gracias (Fernández)».
- Si no encuentra el índice, **escanea los títulos internos** (capítulos y secciones)
  y los guarda. En el Índice maestro → **Tema**, cada palabra importante agrupa los títulos de todos los
  libros con el autor al lado: GRACIA → «La gracia y la ley (Zaldívar)», «Gracia y Abraham (Pérez)».
- **Índice maestro** en estilo papel, ordenado por **Título, Autor o Tema**. Cada libro tiene autor
  (se toma del PDF si lo trae) y temas (los cargás vos: mantené apretado un libro → Datos del libro).
  Lista todos los títulos de los libros de la A a la Z (agrupados por letra). Al escribir,
  primero muestra los títulos que coinciden y después busca un tema en todos los libros a la vez (sin importar tildes ni mayúsculas;
  "salv" encuentra salvación, salvador, etc.; con varias palabras busca párrafos que tengan todas)
  y abre el libro justo en ese lugar.
- Lee en voz alta texto pegado, PDF, TXT o páginas web (también desde "Compartir" en otras apps).
- Resalta la oración y la palabra que está leyendo, y va bajando sola.
- Guarda dónde quedaste (palabra exacta) en cada documento.
- **Sigue leyendo con la pantalla bloqueada o con la app minimizada**, con controles en la notificación, la pantalla de bloqueo y los auriculares (pausa sola si desenchufás los auriculares o entra una llamada).
- Tocá cualquier palabra para leer desde ahí. **Leer** arranca desde lo que estás viendo en pantalla
  (si lo que se venía leyendo está a la vista, sigue desde ahí).
- Página con aspecto de **libro de papel**: hoja crema, letra con serifa, texto justificado con sangría,
  títulos centrados y número de página. También modo Blanco y Noche (menú ⋮ → Apariencia).
- **Modo páginas**: se pasan las hojas de costado como un libro; la página se da vuelta sola cuando la
  lectura llega al final de la hoja (menú ⋮ → Modo: páginas ↔ continuo).
- **Portadas**: al agregar un PDF se toma la primera página; o elegí una imagen (mantené apretado el libro).
- **Editar el libro**: mantené apretado un párrafo → Corregir párrafo / Agregar al índice. Menú ⋮ → Índice de este
  libro → Editar índice (cambiar nombre o quitar títulos).
- **Copia de seguridad en Google Drive** (☁ arriba en la biblioteca): guarda todo en un .zip en Drive y se
  actualiza sola. «Restaurar desde Drive» trae los libros sin borrar nada.
- **Marcador** 🔖: botón arriba o mantené apretada una palabra. Si el libro tiene marcador, se abre ahí. Velocidad 0.75x a 3x, elección de voz, tamaño de letra.

## Cómo sacar el APK

**Opción A — GitHub (sin instalar nada):**
1. Creá un repo nuevo en GitHub y subí esta carpeta tal cual.
2. Entrá a la pestaña *Actions* → "Compilar APK" (arranca solo con cada push, o con *Run workflow*).
3. Cuando termine (~5 min), bajá el artefacto **BibliotecaVictor-apk**, descomprimilo y pasale el `.apk` al celular.

**Opción B — Android Studio:** File → Open → esta carpeta → Build → Build APK(s).

En el celular: permití "instalar apps de origen desconocido" para el navegador o el administrador de archivos.

## Notas
- La voz usa el motor de texto a voz del teléfono. Con "Servicios de voz de Google" se resalta palabra por palabra;
  algunos motores (p. ej. Samsung) solo avisan por oración, y en ese caso se resalta la oración.
- Los PDF escaneados (fotos) no tienen texto; para esos haría falta OCR.
- Si el celular corta la lectura al bloquearlo (pasa en algunos Xiaomi, Samsung, Motorola), en Ajustes → Apps → Biblioteca Victor → Batería
  elegí **Sin restricciones**.
- Letra de libro: **Gelasio** (licencia SIL Open Font License, ver FUENTE-Gelasio-LICENCIA-OFL.txt).
