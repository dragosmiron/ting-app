package work.miron.ting.config

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GoogleServicesParserTest {
    @Test
    fun `parses matching work_miron_ting client`() {
        val json =
            """
            {
              "project_info": {
                "project_number": "123456789012",
                "project_id": "my-homelab-ting"
              },
              "client": [
                {
                  "client_info": {
                    "mobilesdk_app_id": "1:123456789012:android:other000",
                    "android_client_info": {
                      "package_name": "com.example.other"
                    }
                  },
                  "api_key": [{ "current_key": "other-key" }]
                },
                {
                  "client_info": {
                    "mobilesdk_app_id": "1:123456789012:android:abcdef123456",
                    "android_client_info": {
                      "package_name": "work.miron.ting"
                    }
                  },
                  "api_key": [{ "current_key": "AIzaSyTestKeyValue" }]
                }
              ]
            }
            """.trimIndent()

        val result = GoogleServicesParser.parse(json)
        assertTrue(result.isSuccess)
        assertEquals(
            FirebaseConfig(
                projectId = "my-homelab-ting",
                applicationId = "1:123456789012:android:abcdef123456",
                apiKey = "AIzaSyTestKeyValue",
                gcmSenderId = "123456789012",
            ),
            result.getOrThrow(),
        )
    }

    @Test
    fun `rejects package mismatch with clear error`() {
        val json =
            """
            {
              "project_info": {
                "project_number": "123456789012",
                "project_id": "my-homelab-ting"
              },
              "client": [
                {
                  "client_info": {
                    "mobilesdk_app_id": "1:123456789012:android:wrong",
                    "android_client_info": {
                      "package_name": "com.example.wrong"
                    }
                  },
                  "api_key": [{ "current_key": "AIzaSyTestKeyValue" }]
                }
              ]
            }
            """.trimIndent()

        val result = GoogleServicesParser.parse(json)
        assertTrue(result.isFailure)
        val message = result.exceptionOrNull()?.message.orEmpty()
        assertTrue(message.contains("work.miron.ting"))
    }

    @Test
    fun `rejects invalid json and missing fields`() {
        assertTrue(GoogleServicesParser.parse("").isFailure)
        assertTrue(GoogleServicesParser.parse("{not-json").isFailure)
        assertTrue(
            GoogleServicesParser.parse("""{"project_info":{"project_id":"a"}}""").isFailure,
        )
    }
}
