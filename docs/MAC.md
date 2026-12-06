# Bambi para Mac (Apple Silicon)

Versión mínima de escritorio: catálogo, búsqueda, ficha (con temporadas y episodios), lista de fuentes y reproducción en **IINA** o **VLC**.

## Cómo se obtiene el .dmg
1. En GitHub: pestaña **Actions** → workflow **Mac app** → **Run workflow**.
2. Espera unos 10–15 minutos. Al terminar, entra en la ejecución y baja el artefacto **Bambi-mac** (zip). Dentro está `Bambi-mac.dmg`.

## Instalación
1. Abre `Bambi-mac.dmg` y arrastra **Bambi** a **Applications**.
2. La app no está firmada con un certificado de Apple, así que el primer arranque la bloqueará:
   - Intenta abrirla una vez (aviso de que no se puede verificar).
   - **Ajustes del Sistema → Privacidad y seguridad** → baja hasta el aviso de Bambi → **Abrir igualmente**.
   - Alternativa en Terminal: `xattr -cr /Applications/Bambi.app`
3. Instala VLC (videolan.org) o IINA (iina.io).

## Primer uso
En **Ajustes** pega tu clave de TMDB y tu token de Real-Debrid, y pulsa **Guardar**. Se guardan en `~/Library/Application Support/Bambi/config.json`.

## Límites de esta versión
- Sin perfiles, Trakt, listas ni progreso de visionado.
- Reproduce con un programa externo, no dentro de la app.
- Fuentes "no en caché" pueden tardar o no arrancar.
- Sin compilar localmente: si el workflow falla, copia las líneas que empiezan por `e:` del log.
