package cleaninglady.core.database

import app.cash.sqldelight.ColumnAdapter
import cleaninglady.core.model.value.FileHash

/** Every `sha256` column (`TEXT AS FileHash`): stored as its 64 lowercase hex characters. */
internal object FileHashAdapter : ColumnAdapter<FileHash, String> {
    override fun decode(databaseValue: String): FileHash = FileHash(databaseValue)

    override fun encode(value: FileHash): String = value.value
}
