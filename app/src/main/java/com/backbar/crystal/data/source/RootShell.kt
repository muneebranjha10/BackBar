package com.backbar.crystal.data.source

import java.io.File
import java.io.InputStream
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object RootShell {
    private const val TIMEOUT_SECONDS = 30L
    private val discard = ProcessBuilder.Redirect.to(File("/dev/null"))

    suspend fun run(command: String): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val process = ProcessBuilder("su", "-c", command)
                .redirectOutput(discard).redirectError(discard).start()
            try {
                process.waitFor(TIMEOUT_SECONDS, TimeUnit.SECONDS) && process.exitValue() == 0
            } finally {
                if (process.isAlive) process.destroyForcibly()
            }
        }.getOrDefault(false)
    }

    suspend fun <T> read(command: String, block: (InputStream) -> T?): T? = withContext(Dispatchers.IO) {
        runCatching {
            val process = ProcessBuilder("su", "-c", command).redirectError(discard).start()
            // Drain stdout concurrently. A full pipe or an unanswered root
            // prompt must not leave the export UI waiting indefinitely.
            val reader = FutureTask<T?> { process.inputStream.use(block) }
            try {
                Thread(reader, "LiquidBarReport").apply { isDaemon = true }.start()
                if (process.waitFor(TIMEOUT_SECONDS, TimeUnit.SECONDS) && process.exitValue() == 0)
                    reader.get(2, TimeUnit.SECONDS) else null
            } finally {
                if (process.isAlive) process.destroyForcibly()
                reader.cancel(true)
            }
        }.getOrNull()
    }
}
