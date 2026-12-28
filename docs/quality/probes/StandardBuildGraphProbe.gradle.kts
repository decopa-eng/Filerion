
tasks.register("standardBuildGraphProbe") {
    doLast {
        val scopes = linkedMapOf(
            "buildscript" to project.buildscript.configurations.getByName("classpath"),
            "lint" to project.configurations.getByName("androidLintTool"),
            "unitTestRuntime" to project.configurations.getByName("debugUnitTestRuntimeClasspath"))
        for ((scope,cfg) in scopes) {
            check(cfg.isCanBeResolved)
            val result = cfg.incoming.resolutionResult
            // Gradle script classpaths can have a synthetic root identifier.
            // Recognize only the actual resolution root, not its display name
            // or implementation class; never skip a non-root component.
            val root = result.rootComponent.get().id
            fun coordinate(id: org.gradle.api.artifacts.component.ComponentIdentifier): String =
                when {
                    id == root -> "root"
                    id is org.gradle.api.artifacts.component.ModuleComponentIdentifier ->
                        listOf(id.group,id.module,id.version).joinToString(":")
                    else -> error("Unexpected non-root component in $scope: " + id.javaClass.name)
                }
            val nodes = result.allComponents.map { coordinate(it.id) }.sorted()
            check(nodes.distinct().size == nodes.size && nodes.count { it == "root" } == 1)
            check(nodes.size in 2..600)
            val edges = result.allDependencies.map {
                check(it is org.gradle.api.artifacts.result.ResolvedDependencyResult) {
                    "Unresolved dependency in $scope: " + it.requested.displayName
                }
                mapOf("from" to coordinate(it.from.id), "to" to coordinate(it.selected.id),
                    "requested" to it.requested.displayName, "constraint" to it.isConstraint)
            }
            check(edges.size in 1..4000)
            println("STANDARD_BUILD_GRAPH " + groovy.json.JsonOutput.toJson(mapOf(
                "scope" to scope, "nodes" to nodes, "edges" to edges)))
        }
    }
}
