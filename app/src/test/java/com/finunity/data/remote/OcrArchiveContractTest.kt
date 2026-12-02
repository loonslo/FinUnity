package com.finunity.data.remote

import com.google.gson.FieldNamingPolicy
import com.google.gson.GsonBuilder
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory

class OcrArchiveContractTest {
    @Test
    fun archivePostsToTheServiceCleanupRoute() {
        runBlocking {
            val client = OkHttpClient.Builder().addInterceptor { chain ->
                val request = chain.request()
                assertEquals("POST", request.method)
                assertEquals("/api/v1/ocr/documents/doc_example:archive", request.url.encodedPath)
                val json = """{"request_id":"req_example","data":{"deleted":true}}"""
                Response.Builder()
                    .request(request)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(json.toResponseBody("application/json".toMediaType()))
                    .build()
            }.build()
            val gson = GsonBuilder().setFieldNamingPolicy(FieldNamingPolicy.LOWER_CASE_WITH_UNDERSCORES)
                .create()
            val api = Retrofit.Builder()
                .baseUrl("https://finunity.example/api/v1/")
                .client(client)
                .addConverterFactory(GsonConverterFactory.create(gson))
                .build()
                .create(FinUnityServiceApi::class.java)

            assertTrue(api.archiveOcrDocument("doc_example").requireData().deleted)
        }
    }
}
