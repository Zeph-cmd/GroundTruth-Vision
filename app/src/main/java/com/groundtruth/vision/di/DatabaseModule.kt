package com.groundtruth.vision.di

import android.content.Context
import androidx.room.Room
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.groundtruth.vision.data.db.GroundTruthDatabase
import com.groundtruth.vision.data.db.PhotoDao
import com.groundtruth.vision.data.db.TripDao
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {

    private val MIGRATION_4_5 = object : Migration(4, 5) {
        override fun migrate(database: SupportSQLiteDatabase) {
            database.execSQL("ALTER TABLE photos ADD COLUMN videoFullPath TEXT DEFAULT NULL")
        }
    }

    private val MIGRATION_5_6 = object : Migration(5, 6) {
        override fun migrate(database: SupportSQLiteDatabase) {
            database.execSQL("ALTER TABLE photos ADD COLUMN accuracy REAL DEFAULT NULL")
        }
    }

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): GroundTruthDatabase {
        return Room.databaseBuilder(
            context,
            GroundTruthDatabase::class.java,
            "groundtruth.db"
        )
            .addMigrations(MIGRATION_4_5, MIGRATION_5_6)
            .fallbackToDestructiveMigration()
            .build()
    }

    @Provides
    fun provideTripDao(database: GroundTruthDatabase): TripDao {
        return database.tripDao()
    }

    @Provides
    fun providePhotoDao(database: GroundTruthDatabase): PhotoDao {
        return database.photoDao()
    }
}
