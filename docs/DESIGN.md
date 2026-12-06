# Homes — Design Guideline

Der visuelle Standard für App-Screens **und** Widgets, damit alles wie *ein*
Produkt wirkt. Neue UI/Widgets richten sich hiernach; Abweichungen sind bewusst
zu begründen. Spiegelt das Web-Frontend von Homes.

> **Farben: mdopp/gestaltung** (dessen ADR 0001), dasselbe Tag, das Homes
> einbettet (`scripts/gestaltung-ref`). `scripts/farben.py --write` erzeugt
> daraus `res/values/gestaltung.xml` (dunkel, Vorgabe) und
> `res/values-notnight-v29/gestaltung.xml` (hell, wenn das Telefon hell ist;
> ab Android 10 — davor bleibt die App dunkel, „dark first“ wie gestaltung).
> Nie von Hand ändern: eine fehlende Farbe wird zuerst ein gestaltung-Token.
> CI (`python3 scripts/farben.py`) scheitert, wenn die Dateien vom Tag
> abweichen, Homes ein anderes Tag pinnt oder irgendwo in `app/src/main` ein
> Farbwert steht, der nicht in `scripts/farben-erlaubt.txt` begründet ist.
>
> **Immer dunkel** (`gestaltung_dunkel_…`, in beiden Themes): die Widgets auf
> ihrem schwarzen Grund (Besitzer, 2026-11-03) und der Startbildschirm, der
> den festen Look des Assistenten trägt (Besitzer, 2026-11-02:
> **Phosphorgrün `#3DDC84` auf `#0C120E`**, die Farben des App-Icons;
> `HomeActivity` erzwingt dafür das dunkle Theme). App-Icon-Shortcuts werden
> *neben fremden* Icons gesehen und behalten das **Markenblau**
> (`homes_brand_blue`). Diese drei sind Bild, nicht Look, und in
> `scripts/farben-erlaubt.txt` begründet.

## Palette (gestaltung-Token → `@color/gestaltung_…`)
| Rolle | Token |
|---|---|
| Fenster, Statusleiste unten | `bg` |
| Erhöht (Statusleiste, Blatt, Dialog) | `panel` |
| Karte, Kachel, Feld, Sprechblase | `card` (Karten-Verlauf `card` → `panel`) |
| Haarlinie von Feld und Ghost-Knopf, Schieber-Spur, Druck-Schleier | `edge` |
| Trennlinie | `line` |
| Text | `ink` |
| Text gedämpft, Hinweise, Platzhalter | `muted` (`faint` nur für Icons und Linien, nie Text) |
| **Akzent** (Knöpfe, Felder im Fokus, Hinweise) | `accent`, Schrift darauf `accent-ink` |
| Akzent-Tönung (Stufen, eigene Sprechblase, Initialen) | `accent-soft` |
| Läuft, gut, abgeschlossen | `ok` |
| An, spielt, offen; Kontext ab der Hälfte | `warn` |
| Folgenschwer, klemmt, blockiert | `bad`, Tönung `bad-soft` |

**Gerätezustände** (`widget/DeviceLook.Ton`), wie Homes' Kacheln
(`internal/pages/kacheln.go`, `farben`): an/spielt/offen `warn`, zu und
abgeschlossen `ok`, Riegel gezogen `accent`, klemmt `bad`, aus und unterwegs
`muted`, nichts bekannt `faint`. Die App zeigt sie in ihrem Theme
(`Ton.farbe`), die Widgets immer dunkel (`Ton.dunkel`).

## Tokens (`res/values/dimens.xml`)
- Radien: `radius_sm 12` (Felder/Chips/Kacheln) · `radius_md 16` (Buttons) · `radius_lg 20` (Cards).
- Abstände: `space_xs 8 · sm 12 · md 16 · lg 24 · xl 32`; Screen-Gutter 24dp.
- Typo: `text_hero 40 · headline 22 · title 17 · body 15 · label 13 · tile 12`.
- Markenblock: `brand_lockup_top · brand_figure_height · brand_rule_bottom ·
  hero_glow_size · text_hero` (Erstauftritt) und dieselben mit `_compact`
  (gekoppelt, #130) — `OnboardingHomeActivity.renderBrand` schaltet um.
- Text-Styles: `Text.Homes.Hero/Headline/Title/Body/Label/Tile` (`res/values/themes.xml`).

## Widgets — allgemein
- Hintergrund immer **`@drawable/widget_bg`** (22dp, dezenter Vertikal-Verlauf, 1dp-Hairline).
- **RemoteViews-sicher:** nur `LinearLayout/FrameLayout/RelativeLayout/GridLayout`,
  `TextView/ImageView/ProgressBar/Button/ImageButton/ListView` — **nie** ein
  nacktes `<View>` (bricht RemoteViews → „Widget kann nicht geladen werden").
- Icons tintbar, aktiver Zustand = Domänen-Akzent, inaktiv = gedämpft.
- Größenadaptiv (tiny/small/wide/medium/large); kein großer leerer Block.

## Auslöser-Kacheln (Kamera, Sprechen, künftige „öffnet X"-Kacheln) — **einheitlich!**
Kacheln, die nur eine Aktion auslösen, folgen **einem** Muster:

1. **Aufbau:** vertikal, zentriert — **Icon oben, einzeiliges Label darunter**. Root
   `widget_bg`, Padding `space_sm` (12dp).
2. **Icon:** gefüllter **Markenblau-Kreis** (`tile_accent_circle`, #3B82F6) mit
   weißem Glyph — signalisiert „antippen". **Gleiche Größe** überall (Kreis **52dp**,
   Glyph-Padding 12dp), **zentriert**. Kein flaches getöntes Glyph, keine
   abweichende Farbe (`#7E9CFF` etc.).
3. **Label:** **einzeilig**, `Text.Homes.Tile`-Größe (12–13sp) **bold**,
   `ink`, `maxLines=1`. **Keine zweite/abgeschnittene Zeile** (kein
   „Kamera öffnen"-Untertitel, der zu „Kamer…" trunkiert).
4. **Konsistenz:** gleiche Icon-Größe, gleiche Position, gleiche Label-Zeilenzahl,
   gleiche Abstände über *alle* Auslöser-Kacheln.

> Kurz: Kamera und Sprechen sollen **identisch** aufgebaut sein — nur Icon + Wort
> unterscheiden sich. Ein gemeinsames Kreis-Drawable (`tile_accent_circle`) und
> ein gemeinsames Kachel-Layout verwenden.

## Geräte-Widgets (Licht/Schalter/Cover)
- **Steuertasten füllen die Breite** (gewichtsbasiert, `layout_weight`), damit bei
  **keiner** Größe ein Button abgeschnitten wird — **nie** feste dp-Breiten, die
  überlaufen (sonst wird z.B. der ▼-Button rechts geclippt).
- **1×1 (TINY):** **Name behalten** (einzeilig, oben, ellipsiert) + der **Toggle
  ist ein tippbares, zustandsgetöntes Domänen-Icon** (kein Button-Kasten, kein „○") —
  Tap = Primäraktion, Name-Tap = PWA. Zustandsbalken unten wie gehabt (#57).
- **Nicht mögliche Aktionen ausgrauen:** eine Cover am Anschlag → die unmögliche
  Richtung ist deaktiviert/gedämpft (offen ⇒ ▲ grau & inert, zu ⇒ ▼ grau & inert).
  Ein grauer Button löst nichts aus.
- Zustand als Balken/Prozent unten; Akzent = Domänenfarbe im aktiven Zustand.

## App-Screens
Der Startbildschirm (`activity_home.xml`, Besitzer 2026-11-27: „nichts
versteckt; jeder Bereich spricht nur so laut, wie es gerade wichtig ist“), von
oben: der Kopf (App-Icon, Name des Assistenten, Linie in Phosphorgrün auf
`#0C120E`, der Claim); **Jetzt** — höchstens zwei Hinweise, nur wenn etwas
Aufmerksamkeit will, je mit ×, sonst fehlt der Abschnitt (`ui/Jetzt.kt`);
**Deine Geräte** — zuoberst leise „+ Gerät als Widget auf den
Startbildschirm“ (eine Zeile, 48 dp, Akzent, keine Karte; Besitzer
2026-11-28), dann was Aufmerksamkeit will, dann was an ist, dann der Rest; **Deine Aufgaben** in einer Zeile mit Zahl (grau, orange erst wenn Homes
eine Aufgabe `dringend` nennt); **Alles auf einen Blick** — jeder Bereich eine
Kachel, drei je Reihe (Bild, Name, eine Zeile Stand von Homes, ein grüner Punkt
und einmal „neu: …“ für Neues, bis die Kachel geöffnet ist,
`item_bereich.xml`, `ui/Ueberblick.kt`; „Energie“ öffnet Homes' Energie-Seite,
seine Zeile „Haus 260 W · heute 5,3 kWh erzeugt“, Besitzer 2026-11-28: kein
Energie-Widget mehr), darunter leise die Spuren;
**Dieses Telefon · <Name>** — eine Zeile (orange, wenn eine Sicherung
überfällig ist) zu einer Seite mit „Sichert auf die Box“, „Ist verbunden
mit“, „Meldet an die Box“ und „Kopplung“ (mit der Version,
`ui/TelefonActivity.kt`); zuletzt **Widget hinzufügen** als Liste, nur für
Werkzeug-Widgets, die Homes anbietet — ohne eines fehlt der Abschnitt (die Karte
bleibt nur für „Zulassen“); darunter die Versionszeile als letzte Zeile. Ungekoppelt
nur die Kopplung (Adresse, „Koppeln", QR-Code). Konsistente
Radien/Abstände/Typo aus den Tokens; runde Karten `card_homes`, alle mit
demselben Innenabstand `card_padding`. Karten sagen in **einer** Zeile, was
etwas tut.

## Deine Geräte — Kacheln
Die Favoriten auf dem Startbildschirm sind Kacheln (Besitzer, 2026-11-04,
`ui/FavoritenAnsicht.kt`, `layout/item_device_tile*.xml`), im Bild der Widgets:
- **Das Bild sagt den Zustand** (`DeviceLook.icon`): Lampe an/aus, Garagentor
  auf/zu, Jalousie oben/unten — eine Jalousie dazwischen aus denselben zwei
  Bildern, das geschlossene bis zur Position über das offene gelegt. Dazu ein
  Kreis in der Zustandsfarbe (`DeviceLook.tint`), und was an oder offen ist,
  bekommt einen leichten Farbschimmer der Kachel. **Worte nur, wo das Bild es
  nicht kann:** „öffnet …“, „nicht erreichbar“, „klemmt“, die Temperatur.
- **Zwei Kacheln je Reihe:** das Bild, rechts daneben der Wert („70 %“, ein
  gedimmtes Licht aus: „aus“, Akzent, gepunktet, tippen öffnet das Blatt),
  darunter der Name ohne angehängtes Raumwort (`DeviceLook.shortName`).
- **Eine Abdeckung nimmt die ganze Reihe:** Bild, Name mit Position darunter,
  rechts ▲ ■ ▼ als Bildknöpfe (40 × 48 dp) — drei davon passen auf einem
  360-dp-Handy nicht in eine halbe Kachel. Kachel oder Position antippen öffnet
  das Blatt (Auf, ½, Zu, Stopp, Regler). Eine Kachel ohne Nachbarn wird ebenso
  eine ganze Zeile.
- **Breitere Bildschirme** (Besitzer, 2026-11-04: Foldable, Tablet; gemischt
  „zu unruhig“): ab zwei Zellen von 312 dp — so breit braucht eine Abdeckung
  ihre eine Zeile — ein Raster gleich breiter Zellen, jede Kachel einzeilig in
  einer Zelle, in der Reihenfolge der Favoriten. Darunter (Handy, auch 600 dp)
  bleibt es wie oben.
- **Keine Ränder**, Kachelgrund `card`, Ecken 20 dp. „Alle →“ steht im Kopf
  der Sektion. Ist die Box nicht erreichbar, sind alle Kacheln grau unter der
  „Stand …“-Zeile.

## Spuren — was die Box nicht hat
Was die Box nicht kann (homes ADR 0001 §10), bleibt als leise Spur stehen,
nie versteckt und nie wie ein Fehler: Titel in `muted`, darunter
der Stand in `muted`, Icon in `faint`, „Hier
anfordern“ als Geister-Knopf (`Widget.Homes.Button.Control`). Kein Rot,
kein Warnzeichen, keine Fehlerwörter (`layout/item_spur.xml`, `ui/Spuren.kt`).
