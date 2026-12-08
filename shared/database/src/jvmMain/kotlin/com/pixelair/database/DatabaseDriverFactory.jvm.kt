package com.pixelair.database

import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver

actual class DatabaseDriverFactory(private val inMemory: Boolean = false) {
    actual fun createDriver(): SqlDriver {
        val url = if (inMemory) {
            JdbcSqliteDriver.IN_MEMORY
        } else {
            val home = System.getProperty("user.home")
            "jdbc:sqlite:$home/.pixelair_offline.db"
        }
        val driver = JdbcSqliteDriver(url)
        runCatching { PixelAirDatabase.Schema.create(driver) }
        return driver
    }
}
