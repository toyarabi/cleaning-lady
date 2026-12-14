plugins {
    alias(libs.plugins.cleaninglady.kmpLibrary)
}

kotlin {
    sourceSets {
        commonMain.dependencies {
            api(project(":core:model"))
        }
        jvmMain.dependencies {
            // Renders a PDF's first page for the file preview.
            implementation(libs.pdfbox)
            // JPEG 2000 images in PDFs (e-books, scans): PDFBox finds the decoder at run time.
            runtimeOnly(libs.jai.imageio.jpeg2000)
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
        }
    }
}
