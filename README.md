<p align="center"><img src="composeApp/icons/icon.png" width="128" alt="Cleaning Lady app icon"></p>

# Cleaning Lady

A desktop app that tidies a folder of scanned and downloaded documents, using AI models that
run on your own machine (or your own server). Your documents never leave your network.

- **Scan** a folder: file types told by their content (not the extension), mismatched extensions,
  unreadable files, and exact duplicates, with a side-by-side compare to pick the copy you keep.
  Files you already have are marked: already in your archive, filed before, or in another scanned folder.
- **Rotate** scans and photos that are sideways or upside down (with Tesseract).
- **Extract** the text: PDF text layers, Office documents, plain text, and OCR of scanned pages and
  images with GLM-OCR in Ollama.
- **Classify** each document (medical, official, invoice, contract, bank statement, ...) and find its
  date with a local model, then review the results by keyboard.
- **Sort** the confirmed documents into folders by type and date, with a dry run and Undo.

![The Folder Scanner after a scan: duplicates, a mismatched extension, and files already in the archive](docs/screenshots/scanner.jpg)

<table>
  <tr>
    <td><img src="docs/screenshots/dashboard.jpg" alt="Dashboard: the chosen folder and what needs attention"></td>
    <td><img src="docs/screenshots/extraction.jpg" alt="Content extraction running"></td>
  </tr>
  <tr>
    <td><img src="docs/screenshots/classification.jpg" alt="Classification: types, dates and confidence, reviewed by keyboard"></td>
    <td><img src="docs/screenshots/cleaning.jpg" alt="Cleaning: a dry run before documents are moved into folders"></td>
  </tr>
</table>

The screenshots show sample data, drawn by the screens' tests: `CL_SCREENSHOTS=$PWD/build/screenshots ./gradlew jvmTest`
writes them as PNGs to that folder.

Built with Kotlin Multiplatform and Compose Multiplatform (JVM desktop), SQLDelight and PDFBox.
The app icon is drawn by [`composeApp/icons/RenderIcon.java`](composeApp/icons/RenderIcon.java):
run `java composeApp/icons/RenderIcon.java composeApp/icons` on macOS after changing it.
Runs on macOS and Windows.

## Document types

The types the model chooses from, the description it reads for each, their folders and colours
come from a JSON file. The app's own, with generic types, is
[`core/model/src/jvmMain/resources/document-types.json`](core/model/src/jvmMain/resources/document-types.json).
To use your own types, put a `document-types.json` in the same format in the app's data folder
(macOS `~/Library/Application Support/CleaningLady/`, Windows `%APPDATA%\CleaningLady\`; `.dev-data/`
when run from the project) and restart the app. It is read once at start; the log says which file
was used, or why yours couldn't be.

```json
{
  "intro": "You sort personal documents, mostly Polish, by type. Read the document text and choose one type:",
  "types": [
    { "id": "TAX", "label": "Tax", "description": "letters and decisions from the tax office.",
      "folder": "Tax/{YYYY}", "color": "red", "example": "decyzja.pdf" }
  ]
}
```

- `id`: upper-case letters, digits and `_`; it is what the database stores, so keep it when you rename the label.
- `folder` (default: the label) may use `{YYYY}`, `{MM}`, `{DD}`, `{YYYY-MM}` and `{date}`.
- `color` (optional): red, blue, ochre, green, violet, teal, magenta, brown, slate, coral, indigo or grey.
- `intro` and the built-in types `UNCLASSIFIED`, `PHOTO` and `EBOOK` may be left out: they are then taken
  from the app's file. The built-in types always come last.
- A document whose type is no longer in the file shows as Unclassified until the type is back.

Descriptions and folders can still be edited in Settings; those edits are kept on your computer.

## Requirements

- JDK 17 or newer
- [Ollama](https://ollama.com), running locally or on another machine you can reach, with:
  - `ollama pull glm-ocr` for OCR
  - `ollama pull qwen3:4b-instruct-2507-q4_K_M` for classification (another model can be chosen in Settings)
- Optional: [Tesseract](https://tesseract-ocr.github.io/tessdoc/Installation.html) with its `osd` data,
  for automatic rotation (`brew install tesseract` on macOS)

## Run

```sh
./run_app.sh            # or: ./gradlew :composeApp:run
```

In development the app keeps its database and logs in `.dev-data/` in the project folder (not
committed). Set the Ollama address in Settings → Ollama; an API key, if your server needs one, is
kept in the macOS Keychain (on other systems, only until the app quits).

## Test

```sh
./gradlew jvmTest
```

## Package

```sh
./gradlew :composeApp:packageDmg     # macOS
./gradlew :composeApp:packageMsi     # Windows
```

## License

[MIT](LICENSE). The IBM Plex fonts are under the SIL Open Font License, see
[core/designsystem/FONTS-LICENSE.txt](core/designsystem/FONTS-LICENSE.txt).
