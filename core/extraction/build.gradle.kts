plugins {
    alias(libs.plugins.cleaninglady.kmpLibrary)
}

kotlin {
    sourceSets {
        commonMain.dependencies {
            api(project(":core:model"))
            // Image text recognition (GLM-OCR) runs in Ollama.
            api(project(":core:ollama"))
            implementation(libs.kotlin.logging)
        }
        jvmMain.dependencies {
            // resolveInside: files are only read inside the scanned folder.
            implementation(project(":core:filesystem"))
            // Reads the text layer of PDFs.
            implementation(libs.pdfbox)
            // JPEG 2000 images in PDFs (e-books, scans): PDFBox finds the decoder at run time.
            runtimeOnly(libs.jai.imageio.jpeg2000)
            // Reads Office documents: Microsoft formats (Word, Excel, PowerPoint, Outlook, RTF) and OpenDocument.
            implementation(libs.tika.core)
            implementation(libs.tika.parser.microsoft)
            implementation(libs.tika.parser.miscoffice)
            // POI (inside Tika) logs through Log4j's API: pass it on to SLF4J as well.
            runtimeOnly(libs.log4j.to.slf4j)
            // kotlin-logging's JVM logger calls SLF4J; the app supplies Logback.
            implementation(libs.slf4j.api)
        }
        jvmTest.dependencies {
            implementation(project(":core:testing"))
        }
    }
}
