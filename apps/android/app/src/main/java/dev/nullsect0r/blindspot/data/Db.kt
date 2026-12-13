package dev.nullsect0r.blindspot.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory
import java.io.File
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

enum class PlaceKind { HOME, WORK, FAVOURITE, RECENT }

@Entity(tableName = "place", indices = [Index("kind")])
data class Place(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val kind: PlaceKind,
    val name: String,
    val detail: String? = null,
    val lat: Double,
    val lon: Double,
    val updatedAt: Long = System.currentTimeMillis(),
)

/** One drive in Trips & exposure (FlockHopper Pro's pattern of life, encrypted and on the phone). */
@Entity(tableName = "trip")
data class Trip(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val startedAt: Long,
    val endedAt: Long? = null,
    val mode: String, // navigate | freedrive
    val title: String? = null,
    val distanceM: Double = 0.0,
    val cameras: Int = 0,
    /** The driven track, polyline6. */
    val track: String = "",
)

@Entity(tableName = "trip_camera", primaryKeys = ["tripId", "cameraId"])
data class TripCamera(
    val tripId: Long,
    val cameraId: String,
    val lat: Double,
    val lon: Double,
    val brand: String?,
    val operator: String?,
    val passedAt: Long,
)

/** A camera the user marked. [osmState]: local, queued (waiting to upload), submitted. */
@Entity(tableName = "user_camera")
data class UserCamera(
    @PrimaryKey val id: String,
    val lat: Double,
    val lon: Double,
    val directions: String = "",
    val brand: String? = null,
    val operator: String? = null,
    val note: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val osmState: String = "local",
    val osmNodeId: Long? = null,
)

/** An OSM edit waiting for (or done by) the uploader; queued while offline. */
@Entity(tableName = "osm_edit")
data class OsmEdit(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val kind: String, // add | fix | delete
    val userCameraId: String? = null,
    val osmNodeId: Long? = null,
    val lat: Double,
    val lon: Double,
    val tagsJson: String,
    val state: String = "queued", // queued | uploading | done | failed
    val error: String? = null,
    val changesetId: Long? = null,
    val createdAt: Long = System.currentTimeMillis(),
)

@Entity(tableName = "watched_area")
data class WatchedArea(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val lat: Double,
    val lon: Double,
    val radiusM: Double,
    /** Camera ids inside at the last check, comma-separated. */
    val known: String = "",
    val checkedAt: Long = 0,
)

@Entity(tableName = "camera_change", indices = [Index("areaId")])
data class CameraChange(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val areaId: Long,
    val cameraId: String,
    val added: Boolean,
    val lat: Double,
    val lon: Double,
    val brand: String?,
    val at: Long,
)

@Dao
interface PlaceDao {
    @Query("SELECT * FROM place WHERE kind != 'RECENT' ORDER BY kind, name")
    fun saved(): Flow<List<Place>>

    @Query("SELECT * FROM place WHERE kind = 'RECENT' ORDER BY updatedAt DESC LIMIT 20")
    fun recents(): Flow<List<Place>>

    @Query("SELECT * FROM place WHERE kind = :kind LIMIT 1")
    suspend fun byKind(kind: PlaceKind): Place?

    @Upsert suspend fun upsert(p: Place): Long

    @Query("DELETE FROM place WHERE id = :id") suspend fun delete(id: Long)

    @Query("DELETE FROM place WHERE kind = 'RECENT' AND ABS(lat - :lat) < 0.00005 AND ABS(lon - :lon) < 0.00005")
    suspend fun deleteRecentAt(lat: Double, lon: Double)

    @Query("DELETE FROM place WHERE kind = 'RECENT' AND id NOT IN (SELECT id FROM place WHERE kind = 'RECENT' ORDER BY updatedAt DESC LIMIT 20)")
    suspend fun trimRecents()

    @Query("DELETE FROM place WHERE kind = 'RECENT'") suspend fun clearRecents()
}

@Dao
interface TripDao {
    @Insert suspend fun insert(t: Trip): Long
    @Upsert suspend fun update(t: Trip)
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun addCamera(c: TripCamera)
    @Query("SELECT * FROM trip ORDER BY startedAt DESC") fun all(): Flow<List<Trip>>
    @Query("SELECT * FROM trip WHERE id = :id") suspend fun get(id: Long): Trip?
    @Query("SELECT * FROM trip_camera WHERE tripId = :id ORDER BY passedAt") suspend fun cameras(id: Long): List<TripCamera>
    @Query("SELECT * FROM trip_camera ORDER BY passedAt DESC") fun allCameras(): Flow<List<TripCamera>>
    @Query("DELETE FROM trip WHERE startedAt < :before") suspend fun deleteBefore(before: Long)
    @Query("DELETE FROM trip_camera WHERE tripId NOT IN (SELECT id FROM trip)") suspend fun orphanCameras()
    @Query("DELETE FROM trip WHERE id = :id") suspend fun delete(id: Long)
    @Query("DELETE FROM trip") suspend fun deleteAllTrips()
    @Query("DELETE FROM trip_camera") suspend fun deleteAllCameras()
}

@Dao
interface CameraDao {
    @Query("SELECT * FROM user_camera ORDER BY createdAt DESC") fun userCameras(): Flow<List<UserCamera>>
    @Query("SELECT * FROM user_camera") suspend fun userCamerasNow(): List<UserCamera>
    @Upsert suspend fun upsertUser(c: UserCamera)
    @Query("DELETE FROM user_camera WHERE id = :id") suspend fun deleteUser(id: String)

    @Insert suspend fun queue(e: OsmEdit): Long
    @Upsert suspend fun updateEdit(e: OsmEdit)
    @Query("SELECT * FROM osm_edit WHERE state IN ('queued','failed') ORDER BY id") suspend fun pendingEdits(): List<OsmEdit>
    @Query("SELECT * FROM osm_edit ORDER BY id DESC") fun edits(): Flow<List<OsmEdit>>

    @Query("SELECT * FROM watched_area ORDER BY name") fun areas(): Flow<List<WatchedArea>>
    @Query("SELECT * FROM watched_area") suspend fun areasNow(): List<WatchedArea>
    @Upsert suspend fun upsertArea(a: WatchedArea): Long
    @Query("DELETE FROM watched_area WHERE id = :id") suspend fun deleteArea(id: Long)
    @Insert suspend fun addChange(c: CameraChange)
    @Query("SELECT * FROM camera_change ORDER BY at DESC LIMIT 200") fun changes(): Flow<List<CameraChange>>
}

@Database(entities = [Place::class, Trip::class, TripCamera::class, UserCamera::class, OsmEdit::class, WatchedArea::class, CameraChange::class], version = 1, exportSchema = false)
abstract class Db : RoomDatabase() {
    abstract fun places(): PlaceDao
    abstract fun trips(): TripDao
    abstract fun cameras(): CameraDao

    companion object {
        fun open(ctx: Context): Db {
            System.loadLibrary("sqlcipher")
            val key = DbKey.get(ctx)
            return Room.databaseBuilder(ctx, Db::class.java, "blindspot.db")
                .openHelperFactory(SupportOpenHelperFactory(key))
                .build()
        }
    }
}

/**
 * The database passphrase: 32 random bytes, stored only encrypted by an AES-GCM key that never
 * leaves the Android Keystore. Uninstalling the app (or clearing its data) loses both.
 */
object DbKey {
    private const val ALIAS = "blindspot-db"

    fun get(ctx: Context): ByteArray {
        val f = File(ctx.noBackupFilesDir, "db.key")
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val sk = (ks.getKey(ALIAS, null) as? SecretKey) ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build())
        }.generateKey()
        if (f.exists()) {
            runCatching {
                val b = f.readBytes()
                val c = Cipher.getInstance("AES/GCM/NoPadding")
                c.init(Cipher.DECRYPT_MODE, sk, GCMParameterSpec(128, b.copyOfRange(0, 12)))
                return c.doFinal(b.copyOfRange(12, b.size))
            }
            // The key or file is unusable (restored from another device): start a new database.
            ctx.deleteDatabase("blindspot.db")
        }
        val raw = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, sk)
        f.writeBytes(c.iv + c.doFinal(raw))
        return raw
    }
}
