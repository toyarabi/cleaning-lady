plugins {
    alias(libs.plugins.cleaninglady.kmpLibrary)
}

kotlin {
    sourceSets {
        commonMain.dependencies {
            api(project(":core:model"))
            // Rotating files rescans the folder and shares the scan's work lock and Trash.
            api(project(":core:scanning"))
            implementation(libs.kotlin.logging)
        }
        jvmMain.dependencies {
            // Which PDF pages are scans (the text extraction's page check).
            implementation(project(":core:extraction"))
            // Renders scanned PDF pages for the check and turns pages.
            implementation(libs.pdfbox)
            // JPEG 2000 images in PDFs (e-books, scans): PDFBox finds the decoder at run time.
            runtimeOnly(libs.jai.imageio.jpeg2000)
            // kotlin-logging's JVM logger calls SLF4J; the app supplies Logback.
            implementation(libs.slf4j.api)
        }
        jvmTest.dependencies {
            implementation(project(":core:testing"))
            // Reads the EXIF of a turned JPEG back, as the photo dates do.
            implementation(libs.metadata.extractor)
        }
    }
}
