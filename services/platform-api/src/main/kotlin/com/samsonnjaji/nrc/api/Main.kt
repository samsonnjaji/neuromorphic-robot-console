package com.samsonnjaji.nrc.api

import com.samsonnjaji.nrc.api.artifacts.ArtifactMaintenanceConfig
import com.samsonnjaji.nrc.api.artifacts.ArtifactMaintenanceService
import com.samsonnjaji.nrc.api.artifacts.JdbcArtifactRepository
import com.samsonnjaji.nrc.api.database.createNrcDataSource
import com.samsonnjaji.nrc.api.experiments.JdbcExperimentRepository
import com.samsonnjaji.nrc.api.experiments.JdbcExperimentRunRepository
import com.samsonnjaji.nrc.api.experiments.JdbcRecordingSessionRepository
import com.samsonnjaji.nrc.api.storage.S3CompatibleArtifactObjectStorage
import com.samsonnjaji.nrc.api.storage.S3ObjectStorageConfig
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.flywaydb.core.Flyway
import java.io.File
import java.net.URI

fun main() {
    val host = System.getenv("NRC_API_HOST")?.takeIf { it.isNotBlank() } ?: "127.0.0.1"
    val port = System.getenv("NRC_API_PORT")?.toIntOrNull() ?: 8080
    val apiToken = System.getenv("NRC_API_TOKEN")?.takeIf { it.isNotBlank() }
    requireSafeExposure(host, apiToken)

    val webClientDirectory = System.getenv("NRC_WEB_DIR")?.takeIf { it.isNotBlank() }?.let(::File)
    require(webClientDirectory == null || File(webClientDirectory, "index.html").isFile) {
        "NRC_WEB_DIR ($webClientDirectory) does not contain index.html."
    }

    val databaseUrl = requireNotNull(System.getenv("NRC_DATABASE_URL")?.takeIf { it.isNotBlank() }) {
        "NRC_DATABASE_URL is required, for example jdbc:postgresql://localhost:5432/nrc."
    }
    val databasePassword = requireNotNull(System.getenv("NRC_DATABASE_PASSWORD")) {
        "NRC_DATABASE_PASSWORD is required."
    }
    val dataSource = createNrcDataSource(databaseUrl, System.getenv("NRC_DATABASE_USER") ?: "nrc", databasePassword)
    Flyway.configure().dataSource(dataSource).locations("classpath:db/migration").load().migrate()
    val artifactRepository = JdbcArtifactRepository(dataSource)

    val objectStorageEndpoint = System.getenv("NRC_OBJECT_STORE_ENDPOINT")?.takeIf { it.isNotBlank() }
    val artifactObjectStorage = objectStorageEndpoint?.let { endpoint ->
        val accessKey = requireNotNull(System.getenv("NRC_OBJECT_STORE_ACCESS_KEY")) {
            "NRC_OBJECT_STORE_ACCESS_KEY is required when object storage is configured."
        }
        val secretKey = requireNotNull(System.getenv("NRC_OBJECT_STORE_SECRET_KEY")) {
            "NRC_OBJECT_STORE_SECRET_KEY is required when object storage is configured."
        }
        S3CompatibleArtifactObjectStorage(
            S3ObjectStorageConfig(
                endpoint = URI.create(endpoint),
                bucket = System.getenv("NRC_OBJECT_STORE_BUCKET")?.takeIf { it.isNotBlank() } ?: "nrc-artifacts",
                accessKey = accessKey,
                secretKey = secretKey,
                region = System.getenv("NRC_OBJECT_STORE_REGION") ?: "us-east-1",
                pathStyleAccess = System.getenv("NRC_OBJECT_STORE_PATH_STYLE")?.toBooleanStrictOrNull() ?: true,
                presignTtlSeconds = System.getenv("NRC_OBJECT_STORE_PRESIGN_TTL_SECONDS")?.toLongOrNull() ?: 900
            )
        ).also { storage ->
            storage.ensureBucket()
        }
    }

    if (artifactObjectStorage == null) {
        println("NRC_OBJECT_STORE_ENDPOINT is not configured; artifact upload/download endpoints will return 503.")
    }

    val maintenanceConfig = ArtifactMaintenanceConfig.fromEnvironment()
    val maintenanceScope = if (artifactObjectStorage != null) {
        CoroutineScope(SupervisorJob() + Dispatchers.IO).also { scope ->
            val service = ArtifactMaintenanceService(artifactRepository, artifactObjectStorage, maintenanceConfig)
            scope.launch { service.runPeriodically() }
        }
    } else {
        null
    }

    Runtime.getRuntime().addShutdownHook(Thread {
        maintenanceScope?.cancel()
        artifactObjectStorage?.close()
        dataSource.close()
    })

    embeddedServer(
        Netty,
        host = host,
        port = port,
        module = {
            module(
                experimentRepository = JdbcExperimentRepository(dataSource),
                experimentRunRepository = JdbcExperimentRunRepository(dataSource),
                recordingSessionRepository = JdbcRecordingSessionRepository(dataSource),
                artifactRepository = artifactRepository,
                artifactObjectStorage = artifactObjectStorage,
                artifactMaintenanceConfig = maintenanceConfig,
                apiToken = apiToken,
                webClientDirectory = webClientDirectory,
                databaseReady = { runCatching { dataSource.connection.use { it.isValid(2) } }.getOrDefault(false) }
            )
        }
    ).start(wait = true)
}
