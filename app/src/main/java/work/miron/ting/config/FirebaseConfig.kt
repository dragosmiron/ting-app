package work.miron.ting.config

/**
 * Runtime Firebase configuration extracted from google-services.json or entered manually.
 */
data class FirebaseConfig(
    val projectId: String,
    val applicationId: String,
    val apiKey: String,
    val gcmSenderId: String,
) {
    fun isValid(): Boolean =
        projectId.isNotBlank() &&
            applicationId.isNotBlank() &&
            apiKey.isNotBlank() &&
            gcmSenderId.isNotBlank()
}
