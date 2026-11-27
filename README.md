# Disney Hits

Ein Hitster-Klon mit deutschen Disney-Liedern: Karte scannen, Lied läuft über Spotify, Jahr raten.

## APK installieren

Unter **Releases** die neueste `DisneyHits.apk` auf dem Handy herunterladen und öffnen
(einmalig „Installation aus unbekannten Quellen“ erlauben).

## Spotify einrichten (einmalig)

Voraussetzung: **Spotify Premium** und die Spotify-App auf dem Handy.

1. Auf <https://developer.spotify.com/dashboard> mit deinem Spotify-Konto eine App anlegen.
   - Bei „Which API/SDKs are you planning to use?“ **Web API** anhaken.
   - Als **Redirect URI** genau `disneyhits://callback` eintragen.
2. Die **Client ID** der App kopieren.
3. In Disney Hits oben rechts auf **Spotify** tippen, Client-ID einfügen, **Verbinden**.

Die App steuert dann die Spotify-App auf dem Handy. Läuft Spotify gerade nicht,
öffnet Disney Hits sie kurz – danach zurückwechseln, das Lied startet.

## Spielen

- **Karte scannen**: QR-Code der gedruckten Karte scannen, das Lied startet.
- **Auflösen**: Karte umdrehen und Titel, Film und Jahr sehen.
- **Falscher Song?**: nächsten Spotify-Treffer abspielen.
- **Zufallslied**: ohne Karten spielen.

## Bauen

Jeder Push auf `main` baut die APK per GitHub Actions und legt ein Release an.
Lokal: `gradle :app:assembleRelease` (Android SDK nötig).

Die Liederliste liegt in `app/src/main/assets/songs.json`.
