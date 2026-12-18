package work.miron.ting.config

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * Parses a Firebase google-services.json file for the expected Android package name.
 */
object GoogleServicesParser {
    const val DEFAULT_PACKAGE_NAME = "work.miron.ting"

    fun parse(
        rawJson: String,
        expectedPackageName: String = DEFAULT_PACKAGE_NAME,
    ): Result<FirebaseConfig> {
        if (rawJson.isBlank()) {
            return Result.failure(IllegalArgumentException("google-services.json is empty"))
        }

        val root =
            try {
                JSONObject(rawJson)
            } catch (e: JSONException) {
                return Result.failure(IllegalArgumentException("Invalid JSON: ${e.message}", e))
            }

        val projectInfo =
            root.optJSONObject("project_info")
                ?: return Result.failure(IllegalArgumentException("Missing project_info in google-services.json"))

        val projectId = projectInfo.optString("project_id", "").trim()
        val projectNumber = projectInfo.optString("project_number", "").trim()
        if (projectId.isEmpty() || projectNumber.isEmpty()) {
            return Result.failure(
                IllegalArgumentException("Missing project_id or project_number in project_info"),
            )
        }

        val clients =
            root.optJSONArray("client")
                ?: return Result.failure(IllegalArgumentException("Missing client array in google-services.json"))

        val matchingClient =
            findClientForPackage(clients, expectedPackageName)
                ?: return Result.failure(
                    IllegalArgumentException(
                        "No client entry found for package '$expectedPackageName'. " +
                            "Register '$expectedPackageName' in Firebase Console (leave SHA-1 blank).",
                    ),
                )

        val clientInfo = matchingClient.optJSONObject("client_info")
        val mobileSdkAppId = clientInfo?.optString("mobilesdk_app_id", "")?.trim().orEmpty()
        if (mobileSdkAppId.isEmpty()) {
            return Result.failure(IllegalArgumentException("Missing mobilesdk_app_id for '$expectedPackageName'"))
        }

        val apiKey =
            extractFirstApiKey(matchingClient)
                ?: return Result.failure(IllegalArgumentException("Missing api_key.current_key for '$expectedPackageName'"))

        return Result.success(
            FirebaseConfig(
                projectId = projectId,
                applicationId = mobileSdkAppId,
                apiKey = apiKey,
                gcmSenderId = projectNumber,
            ),
        )
    }

    private fun findClientForPackage(
        clients: JSONArray,
        expectedPackageName: String,
    ): JSONObject? {
        for (i in 0 until clients.length()) {
            val client = clients.optJSONObject(i) ?: continue
            val packageName =
                client
                    .optJSONObject("client_info")
                    ?.optJSONObject("android_client_info")
                    ?.optString("package_name", "")
                    ?.trim()
            if (packageName == expectedPackageName) {
                return client
            }
        }
        return null
    }

    private fun extractFirstApiKey(client: JSONObject): String? {
        val keys = client.optJSONArray("api_key") ?: return null
        for (i in 0 until keys.length()) {
            val key = keys.optJSONObject(i)?.optString("current_key", "")?.trim()
            if (!key.isNullOrEmpty()) {
                return key
            }
        }
        return null
    }
}
