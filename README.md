# Lambda

OMR scanner and MCQ question-paper maker for Android (Kotlin, Jetpack Compose).

- Scan the 100-question OMR-100 A4 sheet (red or black & white print) from the camera or gallery
- The OMR-100 reader is a bundled Python script (not viewable or editable in the app)
- Save the processed sheet image, with obtained marks written on it, to the device
- Export a PDF as question only, answer key only, or question + key
- Import a question paper from JSON (each question can carry its answer), edit it in the app
- Live camera that finds the 4 corner marks on any background and at any angle (red or black & white print) and captures automatically
- Photos are cut out and straightened before they are read
- Student profiles (auto roll and registration, phone numbers), CSV import / export
- Merit list per exam (PDF / CSV), full backup and restore
- Separate APKs for arm64-v8a, armeabi-v7a, x86 and x86_64, signed in CI with the key from repository secrets
- Save the answer key by hand, paste it, or take it from the JSON
- Roll and registration number are read from the sheet; marks, negative marking, per-sheet results, CSV export
- Custom sheet profiles: calibrate your own OMR sheet from a photo (up to 100 questions, 2-4 options)
- Python sheet profiles: paste code defining `scan(image_path)` that returns `{"answers": [...], "roll": "", "reg": "", "debug": image}` (Python 3.8, numpy, OpenCV 4.5, Pillow included)
- Bundled printable OMR sheet PDFs (red and B&W)

Package: `com.devfahim00.lambda`

## JSON format

```json
{
  "title": "Physics Model Test",
  "subject": "Physics",
  "info": "Time: 30 min | Full marks: 20",
  "negative": 0.25,
  "questions": [
    { "q": "What is the SI unit of force?", "options": ["Joule", "Newton", "Watt", "Pascal"], "answer": "B" },
    { "q": "Speed of light is about?", "options": ["3x10^6", "3x10^7", "3x10^8", "3x10^9"], "answer": 3 }
  ]
}
```

`answer` is a letter (A-D) or a number 1-4 (1 = A). A top-level `"key": "BCAD..."` also works.

## Build

Pushing to `main` runs the GitHub Actions workflow, which builds the APK and attaches it to a GitHub Release.
Locally: `./gradlew assembleRelease` (JDK 17, Android SDK 34).
