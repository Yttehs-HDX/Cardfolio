package com.shettydev.cardfolio.wealthfolio

/** Device-local credential storage. Secrets are never included in portable backups. */
interface CredentialStore {
    fun save(id: String, secret: String)
    fun load(id: String): String?
    fun delete(id: String)
}
