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
    ): Result<FirebaseConfig> =
        if (rawJson.isBlank()) {
            Result.failure(IllegalArgumentException("google-services.json is empty"))
        } else {
            try {
                parseRoot(JSONObject(rawJson), expectedPackageName)
            } catch (e: JSONException) {
                Result.failure(IllegalArgumentException("Invalid JSON: ${e.message}", e))
            } catch (e: IllegalArgumentException) {
                Result.failure(e)
            }
        }

    private fun parseRoot(
        root: JSONObject,
        expectedPackageName: String,
    ): Result<FirebaseConfig> {
        val projectInfo =
            requireNotNull(root.optJSONObject("project_info")) { "Missing project_info in google-services.json" }
        val projectId = projectInfo.optString("project_id", "").trim()
        val projectNumber = projectInfo.optString("project_number", "").trim()
        require(projectId.isNotEmpty() && projectNumber.isNotEmpty()) {
            "Missing project_id or project_number in project_info"
        }

        val clients =
            requireNotNull(root.optJSONArray("client")) { "Missing client array in google-services.json" }
        val matchingClient =
            requireNotNull(findClientForPackage(clients, expectedPackageName)) {
                "No client entry found for package '$expectedPackageName'. " +
                    "Register '$expectedPackageName' in Firebase Console (leave SHA-1 blank)."
            }
        val mobileSdkAppId =
            matchingClient
                .optJSONObject("client_info")
                ?.optString("mobilesdk_app_id", "")
                ?.trim()
                .orEmpty()
        require(mobileSdkAppId.isNotEmpty()) {
            "Missing mobilesdk_app_id for '$expectedPackageName'"
        }
        val apiKey =
            requireNotNull(extractFirstApiKey(matchingClient)) {
                "Missing api_key.current_key for '$expectedPackageName'"
            }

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
        var found: String? = null
        for (i in 0 until keys.length()) {
            val key = keys.optJSONObject(i)?.optString("current_key", "")?.trim()
            if (!key.isNullOrEmpty()) {
                found = key
                break
            }
        }
        return found
    }
}
