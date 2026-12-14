package com.timewatch.shared.model

/**
 * A company server this device works for. Every time entry belongs to exactly one account,
 * which keeps each company's data separate. [serverUrl] is null for a local-only account.
 */
data class ServerAccount(
    val id: String,
    val displayName: String,
    val serverUrl: String?,
    val employeeId: String?,
)
