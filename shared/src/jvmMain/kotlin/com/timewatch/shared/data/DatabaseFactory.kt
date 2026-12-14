package com.timewatch.shared.data

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import com.timewatch.shared.db.TimewatchDatabase
import java.util.Properties

/** [url] e.g. "jdbc:sqlite:timewatch.db", or [JdbcSqliteDriver.IN_MEMORY] for tests. */
fun createTimewatchDatabase(url: String): TimewatchDatabase {
    val driver = JdbcSqliteDriver(url, Properties().apply { put("foreign_keys", "true") })
    TimewatchDatabase.Schema.create(driver)
    return TimewatchDatabase(driver)
}
