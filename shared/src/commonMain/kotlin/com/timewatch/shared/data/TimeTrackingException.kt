package com.timewatch.shared.data

/** A user action that was rejected because it would make the data inconsistent. Nothing was written. */
class TimeTrackingException(message: String) : Exception(message)
