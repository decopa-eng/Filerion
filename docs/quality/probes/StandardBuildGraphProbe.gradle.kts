
tasks.register("standardBuildGraphProbe") {
    doLast {
        val scopes = linkedMapOf(
            "buildscript" to project.buildscript.configurations.getByName("classpath"),
            "lint" to project.configurations.getByName("androidLintTool"),
            "unitTestRuntime" to project.configurations.getByName("debugUnitTestRuntimeClasspath"))
        for ((scope,cfg) in scopes) {
            check(cfg.isCanBeResolved)
            val result = cfg.incoming.resolutionResult
            fun coordinate(id: org.gradle.api.artifacts.component.ComponentIdentifier): String =
                when (id) {
                    is org.gradle.api.artifacts.component.ModuleComponentIdentifier ->
                        listOf(id.group,id.module,id.version).joinToString(":")
                    is org.gradle.api.artifacts.component.ProjectComponentIdentifier ->
                        "project:" + id.projectPath
                    else -> error("Unexpected component")
                }
            val nodes = result.allComponents.map { coordinate(it.id) }.distinct().sorted()
            check(nodes.size in 2..600)
            val edges = result.allDependencies.map {
                check(it is org.gradle.api.artifacts.result.ResolvedDependencyResult)
                mapOf("from" to coordinate(it.from.id), "to" to coordinate(it.selected.id),
                    "requested" to it.requested.displayName, "constraint" to it.isConstraint)
            }
            check(edges.size in 1..4000)
            println("STANDARD_BUILD_GRAPH " + groovy.json.JsonOutput.toJson(mapOf(
                "scope" to scope, "nodes" to nodes, "edges" to edges)))
        }
    }
}
