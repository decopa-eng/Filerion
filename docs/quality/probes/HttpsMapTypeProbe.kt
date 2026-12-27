private fun fake(headers: Map<out String?, List<String>>): Map<String?, List<String>> {
    val fields = LinkedHashMap<String?, List<String>>()
    fields.putAll(headers)
    return fields
}
fun main() {
    val nonNullable: Map<String, List<String>> = mapOf("Content-Length" to listOf("3"))
    val nullable: Map<String?, List<String>> = mapOf(null to listOf("HTTP/1.1 200 OK"))
    check(fake(nonNullable) == nonNullable)
    check(fake(nullable) == nullable)
    println("MAP_FIXTURE_TYPE_CHECK 2/2 passed")
}
