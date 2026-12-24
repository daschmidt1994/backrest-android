**Neu: Updates direkt in der App**
- Die App schaut höchstens alle 12 Stunden auf GitHub nach einer neuen Version und meldet sie einmal per Benachrichtigung (Kanal „App-Updates“, abschaltbar) und als Hinweis oben auf der Hauptseite.
- „Herunterladen & installieren“ prüft Größe, SHA-256-Prüfsumme, Paketname, Versionsnummer und Signaturschlüssel, erst dann startet der Android-Installer. Beim ersten Mal fragt Android, ob die App Updates installieren darf.
- Manuell: Einstellungen → „Nach Updates suchen“.

**Neu: Repo-Wartung**
- Jedes Repository hat einen Knopf „Wartung“: Snapshots neu einlesen, Statistik, Prüfen (check), alte Snapshots entfernen (forget), Speicher freigeben (prune) und Sperre aufheben (unlock).
- Vor jeder Aufgabe steht, was sie tut; forget, prune und unlock brauchen eine zweite Bestätigung.

**Korrekturen und Sicherheit**
- Hellere Navigationsleiste nur noch ab Android 8.1, wo es sie gibt.
- Build-Werkzeuge mit bekannten Sicherheitslücken aktualisiert (betraf nur das Bauen, nicht die App).
