package cleaninglady.core.database

import app.cash.sqldelight.db.SqlDriver
import cleaninglady.core.database.db.Classification
import cleaninglady.core.database.db.CleaningLadyDatabase
import cleaninglady.core.database.db.Extracted_text
import cleaninglady.core.database.db.File_
import cleaninglady.core.database.db.Filing
import cleaninglady.core.database.db.Left_out
import cleaninglady.core.database.db.Page_rotation
import cleaninglady.core.database.db.Rotation_check
import cleaninglady.core.database.db.Sort_choice
import cleaninglady.core.model.ClassificationRepository
import cleaninglady.core.model.ExtractionRepository
import cleaninglady.core.model.FileRepository
import cleaninglady.core.model.FilingRepository
import cleaninglady.core.model.FolderRepository
import cleaninglady.core.model.LeftOutRepository
import cleaninglady.core.model.RotationRepository
import cleaninglady.core.model.ScanRepository
import cleaninglady.core.model.SortChoiceRepository
import kotlinx.coroutines.CoroutineDispatcher

/** The app's single SQLite database. Open it with `DatabaseFactory`; close it on app exit. */
class AppDatabase internal constructor(
    /** Internal for tests that write what an older or newer version of the app would have. */
    internal val driver: SqlDriver,
    ioDispatcher: CoroutineDispatcher,
) : AutoCloseable {
    private val db = CleaningLadyDatabase(
        driver,
        classificationAdapter = Classification.Adapter(sha256Adapter = FileHashAdapter),
        extracted_textAdapter = Extracted_text.Adapter(sha256Adapter = FileHashAdapter),
        file_Adapter = File_.Adapter(sha256Adapter = FileHashAdapter),
        filingAdapter = Filing.Adapter(sha256Adapter = FileHashAdapter),
        left_outAdapter = Left_out.Adapter(sha256Adapter = FileHashAdapter),
        page_rotationAdapter = Page_rotation.Adapter(sha256Adapter = FileHashAdapter),
        rotation_checkAdapter = Rotation_check.Adapter(sha256Adapter = FileHashAdapter),
        sort_choiceAdapter = Sort_choice.Adapter(sha256Adapter = FileHashAdapter),
    )

    val folders: FolderRepository = SqlFolderRepository(db, ioDispatcher)
    val scans: ScanRepository = SqlScanRepository(db, ioDispatcher)
    val files: FileRepository = SqlFileRepository(db, ioDispatcher)
    val extractions: ExtractionRepository = SqlExtractionRepository(db, ioDispatcher)
    val classifications: ClassificationRepository = SqlClassificationRepository(db, ioDispatcher)
    val rotations: RotationRepository = SqlRotationRepository(db, ioDispatcher)
    val sortChoices: SortChoiceRepository = SqlSortChoiceRepository(db, ioDispatcher)
    val filings: FilingRepository = SqlFilingRepository(db)
    val leftOut: LeftOutRepository = SqlLeftOutRepository(db, ioDispatcher)

    override fun close() = driver.close()
}
