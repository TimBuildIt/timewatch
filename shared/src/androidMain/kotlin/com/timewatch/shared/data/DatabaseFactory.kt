package com.timewatch.shared.data

import android.content.Context
import androidx.sqlite.db.SupportSQLiteDatabase
import app.cash.sqldelight.driver.android.AndroidSqliteDriver
import com.timewatch.shared.db.TimewatchDatabase

fun createTimewatchDatabase(context: Context, name: String = "timewatch.db"): TimewatchDatabase {
    val driver = AndroidSqliteDriver(
        schema = TimewatchDatabase.Schema,
        context = context,
        name = name,
        callback = object : AndroidSqliteDriver.Callback(TimewatchDatabase.Schema) {
            override fun onOpen(db: SupportSQLiteDatabase) {
                db.setForeignKeyConstraintsEnabled(true)
            }
        },
    )
    return TimewatchDatabase(driver)
}
