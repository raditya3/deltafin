package dev.jdtech.jellyfin.database

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room3.Room
import androidx.sqlite.driver.AndroidSQLiteDriver
import androidx.test.core.app.ApplicationProvider
import dev.jdtech.jellyfin.models.DownloadQuality
import dev.jdtech.jellyfin.testing.TestItems
import java.io.File
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** An update of the app must not remove the servers, users and downloads. */
@RunWith(RobolectricTestRunner::class)
class DatabaseMigrationTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    private fun createDatabase(version: Int) {
        val schema = File("schemas/${ServerDatabase::class.java.name}/$version.json")
        val content = Json.parseToJsonElement(schema.readText()).jsonObject["database"]!!.jsonObject
        val file = context.getDatabasePath(NAME)
        file.parentFile!!.mkdirs()
        SQLiteDatabase.openOrCreateDatabase(file, null).use { database ->
            for (entity in content["entities"]!!.jsonArray.map { it.jsonObject }) {
                val table = entity.text("tableName")
                val indices = entity["indices"]?.jsonArray.orEmpty().map { it.jsonObject }
                for (item in listOf(entity) + indices) {
                    database.execSQL(item.text("createSql").replace("\${TABLE_NAME}", table))
                }
            }
            for (query in content["setupQueries"]!!.jsonArray) {
                database.execSQL(query.jsonPrimitive.content)
            }
            database.execSQL("INSERT INTO servers (id, name) VALUES ('server', 'My server')")
            database.execSQL(
                "INSERT INTO movies (id, serverId, name, overview, runtimeTicks, status) " +
                    "VALUES ('${TestItems.MOVIE_ID}', 'server', 'My movie', '', 0, 'Ended')",
            )
            database.execSQL(
                "INSERT INTO sources (id, itemId, name, type, path) " +
                    "VALUES ('source', '${TestItems.MOVIE_ID}', '', 'LOCAL', '/video')",
            )
            database.version = version
        }
    }

    private fun JsonObject.text(name: String) = getValue(name).jsonPrimitive.content

    private fun assertDataIsKept() = runBlocking {
        // Without the fallback of the app, so that a missing migration fails
        val database =
            Room.databaseBuilder(context, ServerDatabase::class.java, NAME)
                .setDriver(AndroidSQLiteDriver())
                .addMigrations(MIGRATION_6_7)
                .build()
        val dao = database.getServerDatabaseDao()
        assertEquals("My server", dao.getServer("server")!!.name)
        assertEquals("My movie", dao.getMovie(TestItems.MOVIE_ID).name)
        val source = dao.getSource("source")!!
        assertEquals("/video", source.path)
        // Smaller downloads didn't exist before
        assertEquals(DownloadQuality.ORIGINAL, source.quality)
        assertEquals(0, dao.getUnfinishedDownloads().size)
        assertNull(database.getSeerrDao().getAccount(TestItems.MOVIE_ID))
        database.close()
    }

    @Test
    fun `keeps the data of the last version of Findroid`() {
        createDatabase(version = 8)
        assertDataIsKept()
    }

    @Test
    fun `keeps the data of versions without Seerr`() {
        createDatabase(version = 9)
        assertDataIsKept()
    }

    @Test
    fun `keeps the data of versions without smaller downloads`() {
        createDatabase(version = 10)
        assertDataIsKept()
    }

    @Test
    fun `keeps the data of older versions`() {
        createDatabase(version = 6)
        assertDataIsKept()
    }

    private companion object {
        const val NAME = "migration"
    }
}
