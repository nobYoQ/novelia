import groovy.json.JsonOutput
import java.io.ByteArrayOutputStream
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream
import org.gradle.api.artifacts.component.ModuleComponentIdentifier

// 使用实际发行依赖图并包含传递依赖，无需账号或新增插件。
val runtimeLibraries = providers.provider { configurations.getByName("releaseRuntimeClasspath") }
val noticeAssets = layout.buildDirectory.dir("generated/openSourceAssets/open-source")
tasks.register("generateOpenSourceNotices") {
    group = "documentation"
    description = "Bundle project license, full license texts, resolved dependencies and upstream notices."
    inputs.files(runtimeLibraries)
    inputs.files(rootProject.file("LICENSE"), rootProject.file("NOTICE.md"))
    inputs.dir(rootProject.file("licenses"))
    outputs.dir(noticeAssets)
    doLast {
        val output = noticeAssets.get().asFile.apply { mkdirs() }
        val components = runtimeLibraries.get().incoming.resolutionResult.allComponents
            .mapNotNull { it.id as? ModuleComponentIdentifier }
        val report = ByteArrayOutputStream()
        val index = mutableListOf<Map<String, Any>>()
        fun append(text: String) = report.write(text.replace("\r\n", "\n").toByteArray(Charsets.UTF_8))
        fun document(category: String, title: String, source: String, heading: String?, body: String): Map<String, Any> {
            if (heading != null) append("=== $heading ===\n\n")
            val start = report.size()
            append(body)
            val entry = mapOf("category" to category, "title" to title, "source" to source,
                "offset" to start, "length" to report.size() - start)
            index += entry
            append("\n\n")
            return entry
        }
        append("Novelia — 开源许可证与第三方声明\n\n")
        document("项目许可与声明", "来源、版权与第三方声明", "NOTICE.md", null, rootProject.file("NOTICE.md").readText())
        document("项目许可与声明", "GPL-3.0-only", "Novelia 原创代码与文档", "项目许可证：GPL-3.0-only", rootProject.file("LICENSE").readText())
        rootProject.file("licenses").listFiles()!!.filter { it.extension == "txt" }.sortedBy { it.name }.forEach { file ->
            val body = file.readText().replace("\r\n", "\n")
            if (file.name == "ECH-native.txt") {
                append("=== ${file.name} ===\n\n")
                val headers = Regex("(?m)^=== (.+?) ===$").findAll(body).toList()
                require(headers.firstOrNull()?.range?.first == 0) { "Expected component headings in ${file.name}" }
                headers.forEachIndexed { i, header ->
                    val end = headers.getOrNull(i + 1)?.range?.first ?: body.length
                    val component = header.groupValues[1]
                    document("原生组件许可", component, "licenses/${file.name}", component,
                        body.substring(header.range.last + 1, end).trim('\n'))
                }
            } else {
                val title = if (file.name == "ICU-76.1.txt") "ICU 76.1 · Unicode 及数据许可" else file.nameWithoutExtension
                document("第三方许可证", title, "licenses/${file.name}", file.name, body)
            }
        }
        val dependencyHeading = "Release 依赖清单（包括传递依赖；R8 可能移除未使用代码）"
        document("依赖包声明", "发行版依赖清单", "直接依赖与传递依赖的版本", dependencyHeading,
            components.map { it.displayName }.sorted().joinToString("\n"))
        val noticeName = Regex("(?i)(license|notice|copying|copyright)([._-].*)?")
        val collected = mutableSetOf<Pair<String, String>>()
        runtimeLibraries.get().resolvedConfiguration.resolvedArtifacts.sortedBy { it.moduleVersion.id.toString() + it.name }.forEach { artifact ->
            val id = artifact.moduleVersion.id
            fun artifactDocument(path: String, body: String) {
                val location = "$id / $path"
                if (!collected.add(location to body)) return
                val entry = document("依赖包声明", "${id.name} ${id.version}", "${id.group} / $path", location, body)
                // 这两份通用许可直接取自依赖包，两个目录入口共用同一份原文。
                val license = when (id.group to id.name) {
                    "org.jsoup" to "jsoup" -> "MIT"
                    "com.atlassian.commonmark" to "commonmark" -> "BSD-2-Clause"
                    else -> null
                }
                if (license != null && path.substringAfterLast('/').substringBefore('.').equals("LICENSE", ignoreCase = true)) {
                    index += entry + mapOf("category" to "第三方许可证", "title" to license, "source" to location)
                }
            }
            if (artifact.file.extension in setOf("aar", "jar")) ZipFile(artifact.file).use { zip ->
                zip.entries().asSequence().filterNot { it.isDirectory }.sortedBy { it.name }.forEach { entry ->
                    if (noticeName.matches(entry.name.substringAfterLast('/'))) {
                        artifactDocument(entry.name, zip.getInputStream(entry).bufferedReader(Charsets.UTF_8).use { it.readText() })
                    } else if (entry.name == "classes.jar" || (entry.name.startsWith("libs/") && entry.name.endsWith(".jar"))) {
                        ZipInputStream(zip.getInputStream(entry)).use { nested ->
                            var child = nested.nextEntry
                            while (child != null) {
                                if (!child.isDirectory && noticeName.matches(child.name.substringAfterLast('/'))) {
                                    artifactDocument("${entry.name} / ${child.name}", nested.readBytes().toString(Charsets.UTF_8))
                                }
                                child = nested.nextEntry
                            }
                        }
                    }
                }
            }
        }
        output.resolve("NOTICE.txt").outputStream().use { report.writeTo(it) }
        output.resolve("index.json").writeText(JsonOutput.toJson(index), Charsets.UTF_8)
    }
}
