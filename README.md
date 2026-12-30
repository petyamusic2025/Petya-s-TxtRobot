# Petya TxtRobot

Android app dalszövegek TXT-be mentéséhez.

- **Kijelölt szöveg:** a böngészőben kijelölöd a szöveget → ⋮ menü → **Mentés TXT-be**.
- **Előadó összes dala:** az előadó oldalát megosztod a **TxtRobot**-tal (vagy bemásolod a linket), kipipálod a dalokat, és letölti őket külön TXT-kbe, dalonként szünettel.
- **Egy dal:** a dal linkjéből előnézet, javítás, mentés.
- Mentés helye: `Documents/Dalszövegek/<Előadó>/` (a beállításokban módosítható), UTF-8 kódolással.
- Opcionális cirill → latin átírás.
- **Akkordos csere:** mappa kiválasztása → akkordok a pesmarica.rs / tacnaharmonija.rs oldalról a saját szövegre illesztve, mentés: `Documents/Dalszövegek/Akkordos/<mappa>/`.

Csak saját, zenekari használatra.

## Letöltés

Legfrissebb APK: https://github.com/petyamusic2025/Petya-s-TxtRobot/releases/latest/download/Petya-TxtRobot.apk

Minden `main` ágra történő feltöltés után a GitHub Actions automatikusan megépíti az APK-t (`.github/workflows/build.yml`).
