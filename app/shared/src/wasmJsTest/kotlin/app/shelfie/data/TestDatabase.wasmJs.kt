package app.shelfie.data

import app.cash.sqldelight.db.SqlDriver

// The web driver needs a real browser worker; repository tests run on the JVM (Android host) and iOS.
actual suspend fun createTestDriver(): SqlDriver? = null
