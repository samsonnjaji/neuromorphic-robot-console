package com.samsonnjaji.nrc.data.platform

import com.samsonnjaji.nrc.api.model.ApiError
import com.samsonnjaji.nrc.api.model.CreateExperimentRequest
import com.samsonnjaji.nrc.api.model.CreateExperimentRunRequest
import com.samsonnjaji.nrc.api.model.ExperimentRecord
import com.samsonnjaji.nrc.api.model.ExperimentRunRecord
import com.samsonnjaji.nrc.api.model.RobotStatusRecord
import com.samsonnjaji.nrc.api.model.TransitionExperimentRunRequest
import com.samsonnjaji.nrc.domain.mission.MissionHeader
import com.samsonnjaji.nrc.domain.robustness.ConditionReport
import com.samsonnjaji.nrc.domain.robustness.ExperimentSourceType
import com.samsonnjaji.nrc.domain.transport.TelemetryEnvelope
import io.ktor.client.HttpClient
import io.ktor.client.HttpClientConfig
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.HttpTimeoutConfig
import io.ktor.client.plugins.timeout
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.plugins.websocket.webSocket
import io.ktor.client.request.header
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.contentType
import io.ktor.http.encodeURLPathPart
import io.ktor.websocket.Frame
import io.ktor.websocket.readText
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put

/** The API answered with an error; [message] is safe to show to the user. */
class NrcApiException(val status: Int, message: String) : Exception(message)

class NrcApiClient(baseUrl: String, private val token: String = "", certificate: String = "") {
    private val httpBase = baseUrl.trimEnd('/') + "/api/v1"
    private val socketBase = "ws" + httpBase.removePrefix("http")
    private val client = if (certificate.isEmpty()) HttpClient { setUp() } else pinnedHttpClient(certificate) { setUp() }

    private fun HttpClientConfig<*>.setUp() {
        install(WebSockets)
        install(HttpTimeout) {
            requestTimeoutMillis = 15_000
            connectTimeoutMillis = 8_000
        }
    }

    suspend fun robots(): List<RobotStatusRecord> = call(HttpMethod.Get, "/robots")

    /** What the robot saved by itself around its alerts. Only a robot on this network offers it. */
    suspend fun blackBoxRecordings(): List<MissionHeader> = call(HttpMethod.Get, "/black-box")

    suspend fun blackBoxRecording(id: String): String = send(HttpMethod.Get, "/black-box/${id.encodeURLPathPart()}")

    suspend fun experiments(): List<ExperimentRecord> = call(HttpMethod.Get, "/experiments")

    suspend fun runs(experimentId: String): List<ExperimentRunRecord> =
        call(HttpMethod.Get, "/experiments/$experimentId/runs")

    /** Stores a finished comparison as an experiment with one completed run. */
    suspend fun publishReport(name: String, report: ConditionReport): ExperimentRecord {
        val experiment: ExperimentRecord = call(
            HttpMethod.Post, "/experiments",
            json.encodeToString(
                CreateExperimentRequest(
                    name = name,
                    description = "Measured from ${report.missionNames.size} recorded missions.",
                    scenario = ALL_CONDITIONS,
                    sourceType = ExperimentSourceType.PLATFORM_STREAM.name,
                    sourceId = report.robotId,
                    modelIdentifier = NOT_REPORTED,
                    modelVersion = NOT_REPORTED
                )
            )
        )
        val configuration = buildJsonObject {
            put("reportId", report.id)
            put("confidenceThreshold", report.confidenceThreshold)
            put("missionCount", report.missionNames.size)
        }
        val run: ExperimentRunRecord = call(
            HttpMethod.Post, "/experiments/${experiment.id}/runs",
            json.encodeToString(CreateExperimentRunRequest(configuration = configuration))
        )
        transition(run.id, TransitionExperimentRunRequest("RUNNING"))
        transition(
            run.id,
            TransitionExperimentRunRequest("COMPLETED", resultSummary = json.encodeToJsonElement(ConditionReport.serializer(), report).jsonObject)
        )
        return experiment
    }

    /** Suspends until the server closes the stream. A frame that cannot be decoded is passed on as null. */
    suspend fun streamTelemetry(robotId: String, onOpen: () -> Unit, onEnvelope: (TelemetryEnvelope?) -> Unit) {
        client.webSocket(
            urlString = "$socketBase/robots/${robotId.encodeURLPathPart()}/stream",
            request = {
                timeout { requestTimeoutMillis = HttpTimeoutConfig.INFINITE_TIMEOUT_MS }
                if (token.isNotEmpty()) header(HttpHeaders.SecWebSocketProtocol, "nrc.token.$token")
            }
        ) {
            onOpen()
            for (frame in incoming) {
                if (frame is Frame.Text) {
                    onEnvelope(runCatching { json.decodeFromString<TelemetryEnvelope>(frame.readText()) }.getOrNull())
                }
            }
        }
    }

    fun describe(failure: Throwable): String = when (failure) {
        is NrcApiException -> failure.message.orEmpty()
        else -> "Can't reach the NRC server. Check the address, the access token and that the server is running."
    }

    fun close() = client.close()

    private suspend fun transition(runId: String, request: TransitionExperimentRunRequest) {
        send(HttpMethod.Post, "/runs/$runId/transition", json.encodeToString(request))
    }

    private suspend inline fun <reified T> call(method: HttpMethod, path: String, body: String? = null): T =
        json.decodeFromString(send(method, path, body))

    private suspend fun send(method: HttpMethod, path: String, body: String? = null): String {
        val response = client.request(httpBase + path) {
            this.method = method
            if (token.isNotEmpty()) header(HttpHeaders.Authorization, "Bearer $token")
            if (body != null) {
                contentType(ContentType.Application.Json)
                setBody(body)
            }
        }
        val text = response.bodyAsText()
        if (response.status.value in 200..299) return text
        val message = when (response.status.value) {
            401 -> "The server refused the access token. Check it in Settings."
            else -> runCatching { json.decodeFromString<ApiError>(text).message }.getOrNull()
                ?: "The server answered with HTTP ${response.status.value}."
        }
        throw NrcApiException(response.status.value, message)
    }

    companion object {
        /** Scenario value for a run that covers every environment profile. */
        const val ALL_CONDITIONS = "ALL_CONDITIONS"

        /** Telemetry does not say which model produced the detections. */
        private const val NOT_REPORTED = "not reported"

        val json = Json {
            encodeDefaults = true
            ignoreUnknownKeys = true
            explicitNulls = false
        }
    }
}
