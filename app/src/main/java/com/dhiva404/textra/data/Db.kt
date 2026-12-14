package com.dhiva404.textra.data

import android.content.Context
import androidx.room.*
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.dhiva404.textra.domain.*
import com.dhiva404.textra.domain.Target
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

// ------------------------------------------------------------------ entities
@Entity(tableName = "profiles")
data class MappingProfileEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String, val packageName: String?, val orientation: String, val createdAt: Long,
    val backgroundUri: String? = null,
    @ColumnInfo(defaultValue = "0") val lastUsedAt: Long = 0,
)

@Entity(
    tableName = "elements",
    foreignKeys = [ForeignKey(MappingProfileEntity::class, ["id"], ["profileId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("profileId")],
)
data class MappingElementEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val profileId: Long, val type: String,
    val x: Float, val y: Float, val w: Float, val h: Float, val opacity: Float, val color: Int,
    val label: String, val enabled: Boolean, val visible: Boolean,
    val repeatIntervalMs: Long, val holdMs: Long, val endX: Float, val endY: Float, val sensitivity: Float,
    @ColumnInfo(defaultValue = "''") val uid: String = "",
    @ColumnInfo(defaultValue = "''") val icon: String = "",
    @ColumnInfo(defaultValue = "-1") val ctrlX: Float = -1f,
    @ColumnInfo(defaultValue = "-1") val ctrlY: Float = -1f,
    @ColumnInfo(defaultValue = "0") val tapDelayMs: Long = 0,
    @ColumnInfo(defaultValue = "250") val swipeMs: Long = 250,
    @ColumnInfo(defaultValue = "'[]'") val targetsJson: String = "[]",
    @ColumnInfo(defaultValue = "50") val tapDurationMs: Long = 50,
    @ColumnInfo(defaultValue = "'TAP'") val mainMode: String = "TAP",
    @ColumnInfo(defaultValue = "0") val repeatCount: Int = 0,
    @ColumnInfo(defaultValue = "0") val repeatToggle: Boolean = false,
    @ColumnInfo(defaultValue = "''") val joyJson: String = "",
)

@Entity(tableName = "games")
data class GameEntity(
    @PrimaryKey val packageName: String,
    val label: String, val favorite: Boolean, val lastLaunchedAt: Long,
)

@Entity(
    tableName = "sensitivity_profiles",
    foreignKeys = [ForeignKey(MappingProfileEntity::class, ["id"], ["profileId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("profileId")],
)
data class SensitivityProfileEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** null + isPreset=false: the global profile. null + isPreset=true: a saved custom preset. */
    val profileId: Long?, val name: String,
    val x: Float, val y: Float, val swipe: Float, val leftSide: Float, val rightSide: Float, val mouse: Float,
    val isPreset: Boolean,
)

@Entity(
    tableName = "keyboard_bindings",
    foreignKeys = [ForeignKey(MappingProfileEntity::class, ["id"], ["profileId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("profileId")],
)
data class KeyboardBindingEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val profileId: Long, val keyCode: Int, val modifiers: Int, val elementUid: String, val direction: String,
)

@Entity(
    tableName = "mouse_bindings",
    foreignKeys = [ForeignKey(MappingProfileEntity::class, ["id"], ["profileId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("profileId")],
)
data class MouseBindingEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val profileId: Long, val button: String, val elementUid: String,
)

@Entity(
    tableName = "joystick_configs",
    foreignKeys = [ForeignKey(MappingProfileEntity::class, ["id"], ["profileId"], onDelete = ForeignKey.CASCADE)],
)
data class JoystickConfigEntity(
    @PrimaryKey val profileId: Long,
    val deadZone: Float, val sensX: Float, val sensY: Float, val maxDisplacement: Float,
    val smoothing: Float, val returnToCenter: Boolean,
)

@Entity(
    tableName = "multi_target_presets",
    foreignKeys = [ForeignKey(MappingProfileEntity::class, ["id"], ["profileId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("profileId")],
)
data class MultiTargetEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val profileId: Long, val name: String, val targetsJson: String,
)

@Entity(tableName = "user_settings")
data class UserSettingsEntity(@PrimaryKey val key: String, val value: String)

// ------------------------------------------------------------------ DAO
@Dao
abstract class TextraDao {
    // profiles
    @Query("SELECT * FROM profiles ORDER BY createdAt DESC") abstract fun observeProfiles(): Flow<List<MappingProfileEntity>>
    @Query("SELECT * FROM profiles ORDER BY createdAt DESC") abstract suspend fun allProfiles(): List<MappingProfileEntity>
    @Query("SELECT * FROM profiles WHERE lastUsedAt > 0 ORDER BY lastUsedAt DESC LIMIT :n") abstract fun observeRecent(n: Int): Flow<List<MappingProfileEntity>>
    @Query("SELECT * FROM profiles WHERE packageName = :pkg ORDER BY createdAt DESC") abstract fun observeForGame(pkg: String): Flow<List<MappingProfileEntity>>
    @Query("SELECT COUNT(*) FROM profiles") abstract suspend fun profileCount(): Int
    @Query("SELECT * FROM profiles WHERE id = :id") abstract suspend fun profile(id: Long): MappingProfileEntity?
    @Insert abstract suspend fun insertProfile(p: MappingProfileEntity): Long
    @Query("DELETE FROM profiles WHERE id = :id") abstract suspend fun deleteProfile(id: Long)
    @Query("UPDATE profiles SET name = :name WHERE id = :id") abstract suspend fun rename(id: Long, name: String)
    @Query("UPDATE profiles SET orientation = :o WHERE id = :id") abstract suspend fun setOrientation(id: Long, o: String)
    @Query("UPDATE profiles SET packageName = :pkg WHERE id = :id") abstract suspend fun setPackage(id: Long, pkg: String?)
    @Query("UPDATE profiles SET backgroundUri = :uri WHERE id = :id") abstract suspend fun setBackground(id: Long, uri: String?)
    @Query("UPDATE profiles SET lastUsedAt = :t WHERE id = :id") abstract suspend fun touch(id: Long, t: Long)

    // elements
    @Query("SELECT * FROM elements WHERE profileId = :pid ORDER BY id") abstract suspend fun elements(pid: Long): List<MappingElementEntity>
    @Insert abstract suspend fun insertElements(list: List<MappingElementEntity>)
    @Query("DELETE FROM elements WHERE profileId = :pid") abstract suspend fun clearElements(pid: Long)
    @Query("UPDATE elements SET uid = :uid WHERE id = :id") abstract suspend fun setUid(id: Long, uid: String)

    @Transaction
    open suspend fun replaceElements(pid: Long, list: List<MappingElementEntity>) { clearElements(pid); insertElements(list) }

    // games
    @Query("SELECT * FROM games") abstract fun observeGames(): Flow<List<GameEntity>>
    @Query("SELECT * FROM games WHERE packageName = :pkg") abstract suspend fun game(pkg: String): GameEntity?
    @Insert(onConflict = OnConflictStrategy.REPLACE) abstract suspend fun upsertGame(g: GameEntity)

    // bindings
    @Query("SELECT * FROM keyboard_bindings WHERE profileId = :pid ORDER BY id") abstract suspend fun keys(pid: Long): List<KeyboardBindingEntity>
    @Query("DELETE FROM keyboard_bindings WHERE profileId = :pid") abstract suspend fun clearKeys(pid: Long)
    @Insert abstract suspend fun insertKeys(list: List<KeyboardBindingEntity>)
    @Transaction open suspend fun replaceKeys(pid: Long, list: List<KeyboardBindingEntity>) { clearKeys(pid); insertKeys(list) }

    @Query("SELECT * FROM mouse_bindings WHERE profileId = :pid ORDER BY id") abstract suspend fun mouse(pid: Long): List<MouseBindingEntity>
    @Query("DELETE FROM mouse_bindings WHERE profileId = :pid") abstract suspend fun clearMouse(pid: Long)
    @Insert abstract suspend fun insertMouse(list: List<MouseBindingEntity>)
    @Transaction open suspend fun replaceMouse(pid: Long, list: List<MouseBindingEntity>) { clearMouse(pid); insertMouse(list) }

    // joystick
    @Query("SELECT * FROM joystick_configs WHERE profileId = :pid") abstract suspend fun joystick(pid: Long): JoystickConfigEntity?
    @Insert(onConflict = OnConflictStrategy.REPLACE) abstract suspend fun upsertJoystick(j: JoystickConfigEntity)

    // sensitivity
    @Query("SELECT * FROM sensitivity_profiles WHERE profileId = :pid AND isPreset = 0 LIMIT 1") abstract suspend fun sensitivityFor(pid: Long): SensitivityProfileEntity?
    @Query("SELECT * FROM sensitivity_profiles WHERE profileId IS NULL AND isPreset = 0 LIMIT 1") abstract suspend fun globalSensitivity(): SensitivityProfileEntity?
    @Query("SELECT * FROM sensitivity_profiles WHERE isPreset = 1 ORDER BY id") abstract fun observePresets(): Flow<List<SensitivityProfileEntity>>
    @Insert(onConflict = OnConflictStrategy.REPLACE) abstract suspend fun upsertSensitivity(s: SensitivityProfileEntity): Long
    @Query("DELETE FROM sensitivity_profiles WHERE profileId = :pid AND isPreset = 0") abstract suspend fun clearSensitivityFor(pid: Long)
    @Query("DELETE FROM sensitivity_profiles WHERE id = :id AND isPreset = 1") abstract suspend fun deletePreset(id: Long)

    // multi target presets
    @Query("SELECT * FROM multi_target_presets WHERE profileId = :pid ORDER BY id") abstract fun observeMultiPresets(pid: Long): Flow<List<MultiTargetEntity>>
    @Insert abstract suspend fun insertMultiPreset(m: MultiTargetEntity): Long
    @Query("DELETE FROM multi_target_presets WHERE id = :id") abstract suspend fun deleteMultiPreset(id: Long)

    // user settings (small key/value store)
    @Query("SELECT value FROM user_settings WHERE `key` = :key") abstract suspend fun setting(key: String): String?
    @Insert(onConflict = OnConflictStrategy.REPLACE) abstract suspend fun putSetting(s: UserSettingsEntity)
}

// ------------------------------------------------------------------ database
@Database(
    entities = [
        MappingProfileEntity::class, MappingElementEntity::class, GameEntity::class, SensitivityProfileEntity::class,
        KeyboardBindingEntity::class, MouseBindingEntity::class, JoystickConfigEntity::class,
        MultiTargetEntity::class, UserSettingsEntity::class,
    ],
    version = 5, exportSchema = false,
)
abstract class TextraDb : RoomDatabase() {
    abstract fun dao(): TextraDao

    companion object {
        /** v1 (profiles + elements) -> v2. Existing user data is preserved. */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE profiles ADD COLUMN backgroundUri TEXT")
                db.execSQL("ALTER TABLE profiles ADD COLUMN lastUsedAt INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE elements ADD COLUMN uid TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE elements ADD COLUMN icon TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE elements ADD COLUMN ctrlX REAL NOT NULL DEFAULT -1")
                db.execSQL("ALTER TABLE elements ADD COLUMN ctrlY REAL NOT NULL DEFAULT -1")
                db.execSQL("ALTER TABLE elements ADD COLUMN tapDelayMs INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE elements ADD COLUMN swipeMs INTEGER NOT NULL DEFAULT 250")
                db.execSQL("ALTER TABLE elements ADD COLUMN targetsJson TEXT NOT NULL DEFAULT '[]'")
                db.execSQL("UPDATE elements SET uid = lower(hex(randomblob(16))) WHERE uid = ''")

                db.execSQL("CREATE TABLE IF NOT EXISTS games (packageName TEXT NOT NULL, label TEXT NOT NULL, favorite INTEGER NOT NULL, lastLaunchedAt INTEGER NOT NULL, PRIMARY KEY(packageName))")
                db.execSQL("CREATE TABLE IF NOT EXISTS sensitivity_profiles (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, profileId INTEGER, name TEXT NOT NULL, x REAL NOT NULL, y REAL NOT NULL, swipe REAL NOT NULL, leftSide REAL NOT NULL, rightSide REAL NOT NULL, mouse REAL NOT NULL, isPreset INTEGER NOT NULL, FOREIGN KEY(profileId) REFERENCES profiles(id) ON UPDATE NO ACTION ON DELETE CASCADE)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_sensitivity_profiles_profileId ON sensitivity_profiles (profileId)")
                db.execSQL("CREATE TABLE IF NOT EXISTS keyboard_bindings (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, profileId INTEGER NOT NULL, keyCode INTEGER NOT NULL, modifiers INTEGER NOT NULL, elementUid TEXT NOT NULL, direction TEXT NOT NULL, FOREIGN KEY(profileId) REFERENCES profiles(id) ON UPDATE NO ACTION ON DELETE CASCADE)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_keyboard_bindings_profileId ON keyboard_bindings (profileId)")
                db.execSQL("CREATE TABLE IF NOT EXISTS mouse_bindings (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, profileId INTEGER NOT NULL, button TEXT NOT NULL, elementUid TEXT NOT NULL, FOREIGN KEY(profileId) REFERENCES profiles(id) ON UPDATE NO ACTION ON DELETE CASCADE)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_mouse_bindings_profileId ON mouse_bindings (profileId)")
                db.execSQL("CREATE TABLE IF NOT EXISTS joystick_configs (profileId INTEGER NOT NULL, deadZone REAL NOT NULL, sensX REAL NOT NULL, sensY REAL NOT NULL, maxDisplacement REAL NOT NULL, smoothing REAL NOT NULL, returnToCenter INTEGER NOT NULL, PRIMARY KEY(profileId), FOREIGN KEY(profileId) REFERENCES profiles(id) ON UPDATE NO ACTION ON DELETE CASCADE)")
                db.execSQL("CREATE TABLE IF NOT EXISTS multi_target_presets (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, profileId INTEGER NOT NULL, name TEXT NOT NULL, targetsJson TEXT NOT NULL, FOREIGN KEY(profileId) REFERENCES profiles(id) ON UPDATE NO ACTION ON DELETE CASCADE)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_multi_target_presets_profileId ON multi_target_presets (profileId)")
                db.execSQL("CREATE TABLE IF NOT EXISTS user_settings (`key` TEXT NOT NULL, value TEXT NOT NULL, PRIMARY KEY(`key`))")
            }
        }

        /** v2 -> v3: per-button tap duration. */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE elements ADD COLUMN tapDurationMs INTEGER NOT NULL DEFAULT 50")
            }
        }

        /** v3 -> v4: tap mode of Target 1 of a multi-target button. */
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE elements ADD COLUMN mainMode TEXT NOT NULL DEFAULT 'TAP'")
            }
        }

        /** v4 -> v5: repeat count / toggle and per-joystick sensitivity. */
        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE elements ADD COLUMN repeatCount INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE elements ADD COLUMN repeatToggle INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE elements ADD COLUMN joyJson TEXT NOT NULL DEFAULT ''")
            }
        }

        fun build(ctx: Context) = Room.databaseBuilder(ctx, TextraDb::class.java, "textra.db")
            .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5).build()
    }
}

// ------------------------------------------------------------------ mappers
internal fun MappingProfileEntity.toDomain() = MappingProfile(id, name, packageName,
    runCatching { Orientation.valueOf(orientation) }.getOrDefault(Orientation.LANDSCAPE), backgroundUri, lastUsedAt)

internal fun MappingElementEntity.toDomain() = MappingElement(
    id = id, type = runCatching { ElementType.valueOf(type) }.getOrDefault(ElementType.TAP),
    x = x, y = y, w = w, h = h, opacity = opacity, colorArgb = color, label = label, enabled = enabled, visible = visible,
    repeatIntervalMs = repeatIntervalMs, holdMs = holdMs, endX = endX, endY = endY, sensitivity = sensitivity,
    uid = uid.ifBlank { java.util.UUID.randomUUID().toString() }, icon = icon, ctrlX = ctrlX, ctrlY = ctrlY,
    tapDelayMs = tapDelayMs, swipeMs = swipeMs, targets = ProfileJson.targetsFromJson(targetsJson), tapDurationMs = tapDurationMs,
    mainMode = runCatching { TapMode.valueOf(mainMode) }.getOrDefault(TapMode.TAP),
    repeatCount = repeatCount, repeatToggle = repeatToggle, joy = JoySens.decode(joyJson))

internal fun MappingElement.toEntity(pid: Long) = MappingElementEntity(
    0, pid, type.name, x, y, w, h, opacity, colorArgb, label, enabled, visible,
    repeatIntervalMs, holdMs, endX, endY, sensitivity, uid, icon, ctrlX, ctrlY, tapDelayMs, swipeMs,
    ProfileJson.targetsToJson(targets).toString(), tapDurationMs, mainMode.name, repeatCount, repeatToggle, joy.encode())

private fun SensitivityProfileEntity.toValues() = SensitivityProfile(x, y, swipe, leftSide, rightSide, mouse)
private fun SensitivityProfile.toEntity(pid: Long?, name: String, preset: Boolean, id: Long = 0) =
    SensitivityProfileEntity(id, pid, name, x, y, swipe, leftSide, rightSide, mouse, preset)

// ------------------------------------------------------------------ repositories
class ProfileRepository(private val dao: TextraDao) {
    fun observe(): Flow<List<MappingProfile>> = dao.observeProfiles().map { l -> l.map { it.toDomain() } }
    fun observeRecent(n: Int = 5): Flow<List<MappingProfile>> = dao.observeRecent(n).map { l -> l.map { it.toDomain() } }
    fun observeForGame(pkg: String): Flow<List<MappingProfile>> = dao.observeForGame(pkg).map { l -> l.map { it.toDomain() } }
    suspend fun count() = dao.profileCount()
    suspend fun profile(id: Long) = dao.profile(id)?.toDomain()
    suspend fun elements(pid: Long) = dao.elements(pid).map { it.toDomain() }

    suspend fun create(name: String, pkg: String?, o: Orientation = Orientation.LANDSCAPE, starter: Boolean = false): Long {
        val id = dao.insertProfile(MappingProfileEntity(0, name, pkg, o.name, System.currentTimeMillis()))
        if (starter) saveElements(id, StarterLayout.elements())
        return id
    }

    suspend fun saveElements(pid: Long, list: List<MappingElement>) = dao.replaceElements(pid, list.map { it.toEntity(pid) })
    suspend fun rename(id: Long, name: String) = dao.rename(id, name.trim().take(80))
    suspend fun setOrientation(id: Long, o: Orientation) = dao.setOrientation(id, o.name)
    suspend fun setPackage(id: Long, pkg: String?) = dao.setPackage(id, pkg)
    suspend fun setBackground(id: Long, uri: String?) = dao.setBackground(id, uri)
    suspend fun touch(id: Long) = dao.touch(id, System.currentTimeMillis())
    suspend fun delete(id: Long) = dao.deleteProfile(id)

    suspend fun keys(pid: Long) = dao.keys(pid).map {
        KeyBinding(it.id, it.keyCode, it.modifiers, it.elementUid, runCatching { Direction.valueOf(it.direction) }.getOrDefault(Direction.NONE)) }
    suspend fun saveKeys(pid: Long, list: List<KeyBinding>) =
        dao.replaceKeys(pid, list.map { KeyboardBindingEntity(0, pid, it.keyCode, it.modifiers, it.elementUid, it.direction.name) })

    suspend fun mouse(pid: Long) = dao.mouse(pid).mapNotNull { m ->
        runCatching { MouseButton.valueOf(m.button) }.getOrNull()?.let { MouseBinding(m.id, it, m.elementUid) } }
    suspend fun saveMouse(pid: Long, list: List<MouseBinding>) =
        dao.replaceMouse(pid, list.map { MouseBindingEntity(0, pid, it.button.name, it.elementUid) })

    suspend fun joystick(pid: Long): JoystickConfig = dao.joystick(pid)?.let {
        JoystickConfig(it.deadZone, it.sensX, it.sensY, it.maxDisplacement, it.smoothing, it.returnToCenter) } ?: JoystickConfig()
    suspend fun saveJoystick(pid: Long, c: JoystickConfig) =
        dao.upsertJoystick(JoystickConfigEntity(pid, c.deadZone, c.sensX, c.sensY, c.maxDisplacement, c.smoothing, c.returnToCenter))

    /** Profile-specific values, or null if the profile uses the global profile. */
    suspend fun sensitivityFor(pid: Long): SensitivityProfile? = dao.sensitivityFor(pid)?.toValues()
    suspend fun globalSensitivity(): SensitivityProfile = dao.globalSensitivity()?.toValues() ?: SensitivityProfile()
    suspend fun effectiveSensitivity(pid: Long) = sensitivityFor(pid) ?: globalSensitivity()
    suspend fun saveGlobalSensitivity(s: SensitivityProfile) {
        val cur = dao.globalSensitivity()
        dao.upsertSensitivity(s.toEntity(null, "Global", false, cur?.id ?: 0))
    }
    suspend fun saveSensitivityFor(pid: Long, s: SensitivityProfile) {
        val cur = dao.sensitivityFor(pid)
        dao.upsertSensitivity(s.toEntity(pid, "Profile", false, cur?.id ?: 0))
    }
    suspend fun useGlobalSensitivity(pid: Long) = dao.clearSensitivityFor(pid)
    fun observePresets(): Flow<List<SensitivityPreset>> = dao.observePresets().map { l -> l.map { SensitivityPreset(it.id, null, it.name, it.toValues()) } }
    suspend fun savePreset(name: String, s: SensitivityProfile) { dao.upsertSensitivity(s.toEntity(null, name.trim().take(40), true)) }
    suspend fun deletePreset(id: Long) = dao.deletePreset(id)

    fun observeMultiPresets(pid: Long): Flow<List<Pair<Long, Pair<String, List<Target>>>>> =
        dao.observeMultiPresets(pid).map { l -> l.map { it.id to (it.name to ProfileJson.targetsFromJson(it.targetsJson)) } }
    suspend fun saveMultiPreset(pid: Long, name: String, t: List<Target>) {
        dao.insertMultiPreset(MultiTargetEntity(0, pid, name.trim().take(40), ProfileJson.targetsToJson(t).toString()))
    }
    suspend fun deleteMultiPreset(id: Long) = dao.deleteMultiPreset(id)

    // ---- bundles / backup
    suspend fun bundle(id: Long): ProfileBundle? {
        val p = profile(id) ?: return null
        return ProfileBundle(p, elements(id), keys(id), mouse(id), joystick(id), effectiveSensitivity(id))
    }

    suspend fun exportJson(id: Long): String? = bundle(id)?.let { ProfileJson.exportBundle(it) }

    suspend fun importBundle(b: ProfileBundle): Long {
        val id = create(b.profile.name, b.profile.packageName, b.profile.orientation)
        saveElements(id, b.elements); saveKeys(id, b.keys); saveMouse(id, b.mouse)
        saveJoystick(id, b.joystick); saveSensitivityFor(id, b.sensitivity)
        return id
    }

    /** Throws ProfileFormatException on invalid input. Accepts a single profile or a backup file. */
    suspend fun importJson(json: String): Long = ProfileJson.parseAny(json).map { importBundle(it) }.last()

    suspend fun backupJson(): String = ProfileJson.exportBackup(dao.allProfiles().mapNotNull { bundle(it.id) })

    /** Restores every profile in the backup as new profiles (existing profiles are never overwritten). Returns the count. */
    suspend fun restoreJson(json: String): Int = ProfileJson.parseAny(json).onEach { importBundle(it) }.size

    suspend fun duplicate(id: Long): Long? {
        val b = bundle(id) ?: return null
        val copy = b.copy(profile = b.profile.copy(name = b.profile.name + " (copy)"),
            elements = b.elements.map { it.copy(uid = it.uid) }) // uids are per-profile, bindings keep working
        return importBundle(copy)
    }

    suspend fun setting(key: String) = dao.setting(key)
    suspend fun putSetting(key: String, value: String) = dao.putSetting(UserSettingsEntity(key, value))
}

class GameRepository(private val dao: TextraDao) {
    fun observe(): Flow<Map<String, GameEntity>> = dao.observeGames().map { l -> l.associateBy { it.packageName } }
    suspend fun toggleFavorite(pkg: String, label: String) {
        val g = dao.game(pkg) ?: GameEntity(pkg, label, false, 0)
        dao.upsertGame(g.copy(favorite = !g.favorite, label = label))
    }
    suspend fun markLaunched(pkg: String, label: String) {
        val g = dao.game(pkg) ?: GameEntity(pkg, label, false, 0)
        dao.upsertGame(g.copy(lastLaunchedAt = System.currentTimeMillis(), label = label))
    }
}
