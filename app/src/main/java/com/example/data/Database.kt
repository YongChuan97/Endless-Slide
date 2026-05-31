package com.example.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

@Entity(tableName = "high_scores")
data class HighScoreEntity(
  @PrimaryKey val id: Int = 0,
  val maxDistance: Int,
  val timestamp: Long = System.currentTimeMillis()
)

@Dao
interface HighScoreDao {
  @Query("SELECT * FROM high_scores WHERE id = 0 LIMIT 1")
  fun getHighScoreFlow(): Flow<HighScoreEntity?>

  @Query("SELECT * FROM high_scores WHERE id = 0 LIMIT 1")
  suspend fun getHighScoreSync(): HighScoreEntity?

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun insertHighScore(highScore: HighScoreEntity)
}

@Database(entities = [HighScoreEntity::class], version = 1, exportSchema = false)
abstract class AppDatabase : RoomDatabase() {
  abstract fun highScoreDao(): HighScoreDao

  companion object {
    @Volatile
    private var INSTANCE: AppDatabase? = null

    fun getDatabase(context: Context): AppDatabase {
      return INSTANCE ?: synchronized(this) {
        val instance = Room.databaseBuilder(
          context.applicationContext,
          AppDatabase::class.java,
          "endless_slide_database"
        ).build()
        INSTANCE = instance
        instance
      }
    }
  }
}

class GameRepository(private val highScoreDao: HighScoreDao) {
  val highScore: Flow<Int> = highScoreDao.getHighScoreFlow().map { it?.maxDistance ?: 0 }

  suspend fun getHighScoreValue(): Int {
    return highScoreDao.getHighScoreSync()?.maxDistance ?: 0
  }

  suspend fun saveHighScore(score: Int) {
    highScoreDao.insertHighScore(HighScoreEntity(id = 0, maxDistance = score))
  }
}
