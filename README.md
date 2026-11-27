# Disney Hits

Ein Hitster-Klon mit deutschen Disney-Liedern: Karte scannen, Hörprobe läuft in der App, Jahr raten.

## APK installieren

Unter **Releases** die neueste `DisneyHits.apk` auf dem Handy herunterladen und öffnen
(einmalig „Installation aus unbekannten Quellen“ erlauben).

## Musik

Die App spielt eine 30-Sekunden-Hörprobe direkt in der App ab (öffentliche Deezer-Vorschau).
Kein Konto, kein Login, keine andere App nötig – nur Internet.

## Spielen

- **Karte scannen**: QR-Code der gedruckten Karte scannen, das Lied startet.
- **Auflösen**: Karte umdrehen und Titel, Film und Jahr sehen.
- **Falscher Song?**: nächsten Treffer abspielen.
- **Zufallslied**: ohne Karten spielen.

## Bauen

Jeder Push auf `main` baut die APK per GitHub Actions und legt ein Release an.
Lokal: `gradle :app:assembleRelease` (Android SDK nötig).

Die Liederliste liegt in `app/src/main/assets/songs.json`.
