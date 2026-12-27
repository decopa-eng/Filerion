
tasks.register("connectGraphProbe") {
    doLast {
        val cfg = configurations.getByName("debugRuntimeClasspath")
        val components = cfg.incoming.resolutionResult.allComponents
        check(components.size <= 64)
        fun coordinate(id: org.gradle.api.artifacts.component.ComponentIdentifier): String =
            if (id is org.gradle.api.artifacts.component.ModuleComponentIdentifier)
                listOf(id.group, id.module, id.version).joinToString(":")
            else if (id is org.gradle.api.artifacts.component.ProjectComponentIdentifier) "project:" + id.projectPath
            else error("Unexpected component")
        val nodes = components.map { coordinate(it.id) }.sorted()
        val edges = cfg.incoming.resolutionResult.allDependencies.map {
            check(it is org.gradle.api.artifacts.result.ResolvedDependencyResult)
            mapOf("from" to coordinate(it.from.id), "to" to coordinate(it.selected.id),
                "requested" to it.requested.displayName, "constraint" to it.isConstraint)
        }
        check(edges.size <= 512)
        val files = cfg.resolvedConfiguration.resolvedArtifacts.map { artifact ->
            val f = artifact.file
            check(f.isFile && f.length() in 1L..24000000L)
            val hash = java.security.MessageDigest.getInstance("SHA-256")
            f.inputStream().use { stream ->
                val buffer = ByteArray(65536)
                while (true) {
                    val count = stream.read(buffer)
                    if (count < 0) break
                    check(count > 0)
                    hash.update(buffer, 0, count)
                }
            }
            val id = artifact.moduleVersion.id
            mapOf("coordinate" to listOf(id.group,id.name,id.version).joinToString(":"),
                "name" to f.name, "bytes" to f.length(),
                "sha256" to hash.digest().joinToString("") { "%02x".format(it.toInt() and 255) })
        }.sortedBy { it["name"].toString() }
        check(files.size <= 64)
        println("CONNECT_GRAPH " + groovy.json.JsonOutput.toJson(mapOf(
            "nodes" to nodes, "edges" to edges, "artifacts" to files)))
    }
}
