package pl.poznan.pyrtransit.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import pl.poznan.pyrtransit.data.local.dao.GtfsDao
import pl.poznan.pyrtransit.data.local.entity.AgencyEntity
import pl.poznan.pyrtransit.data.local.entity.CalendarDateEntity
import pl.poznan.pyrtransit.data.local.entity.CalendarEntity
import pl.poznan.pyrtransit.data.local.entity.RouteEntity
import pl.poznan.pyrtransit.data.local.entity.ShapePointEntity
import pl.poznan.pyrtransit.data.local.entity.StopEntity
import pl.poznan.pyrtransit.data.local.entity.StopTimeEntity
import pl.poznan.pyrtransit.data.local.entity.TransferEntity
import pl.poznan.pyrtransit.data.local.entity.TripEntity

@Database(
    entities = [
        AgencyEntity::class,
        RouteEntity::class,
        StopEntity::class,
        CalendarEntity::class,
        CalendarDateEntity::class,
        TripEntity::class,
        StopTimeEntity::class,
        ShapePointEntity::class,
        TransferEntity::class
    ],
    version = 4,
    exportSchema = true
)
abstract class GtfsDatabase : RoomDatabase() {
    abstract fun gtfsDao(): GtfsDao

    companion object {
        const val SCHEMA_VERSION = 4
    }
}
