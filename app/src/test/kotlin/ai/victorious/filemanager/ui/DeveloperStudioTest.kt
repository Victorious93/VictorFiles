package ai.victorious.filemanager.ui
class DeveloperStudioTest {
 @org.junit.Test fun branchesAndBounds() {
 val steps = methodFlow(".method static test()V\n:loop\nif-eqz v0, :done\ngoto :loop\n:done\nreturn-void\n.end method")
 check(steps.first().exits == mapOf("True" to 2,"False" to 1))
 check(steps[1].exits["Jump"] == 0)
 check(steps.last().exits.isEmpty())
 check(runCatching { methodFlow(".method a()V\ngoto :bad") }.isFailure)
 check(parseMarks("0-1,3-4",5)==listOf(0..1,3..4))
 for (s in listOf("1-5","2-1","0-2,1-3","")) check(runCatching { parseMarks(s,5) }.isFailure)
 }

 @org.junit.Test fun stretchPreservesFixedPixels() {
     check(previewAxis(4, listOf(1..2), 4, 8).contentEquals(intArrayOf(0,1,1,1,2,2,2,3)))
     check(previewAxis(5, listOf(0..0,4..4), 2, 7).contentEquals(intArrayOf(0,0,1,2,3,4,4)))
     check(previewAxis(3, listOf(1..1), 0, 3).contentEquals(intArrayOf(0,1,2)))
     check(previewAxis(4096, listOf(0..4095), 4096, 768).all { it in 0..4095 })
 }

 @org.junit.Test fun switchesAndCatchRanges() {
    for (packed in listOf(true,false)) {
        val op = if (packed) "packed-switch" else "sparse-switch"
        val data = if (packed) "-0x1\n:a\n:b" else "\n-0x1 -> :a\n0x0 -> :b"
        val source = """
.method static test(I)V
:start
$op p0, :table
:end
.catch Ljava/lang/Error; {:start .. :end} :b
.catchall {:start .. :end} :a
return-void
:a
return-void
:b
return-void
:table
.$op $data
.end $op
.end method
"""
        val flow = methodFlow(source)
        check(flow.size == 4)
        check(flow.first().exits == mapOf("Case -1" to 2,"Case 0" to 3,"Default" to 1,
            "Catch Ljava/lang/Error;" to 3,"Catch all" to 2))
        check(flow[1].exits.isEmpty())
        check(runCatching { methodFlow(source.replace(".end $op","")) }.isFailure)
    }
 }

 @org.junit.Test fun arrayDataIsNotCode() {
    val source = ".method test()V\nfill-array-data v0, :data\nreturn-void\n:data\n.array-data 1\n0x1t\n.end array-data\n.end method"
    check(methodFlow(source).size == 2)
 }

 @org.junit.Test fun graphRoutes() {
    val graph = flowEdges(listOf(
        FlowStep("if", mapOf("True" to 2, "False" to 1)),
        FlowStep("goto", mapOf("Jump" to 0)),
        FlowStep("nop", mapOf("Next" to 3)),
        FlowStep("goto", mapOf("Jump" to 3))
    ))
    check(graph.size == 4)
    check(graph.take(3).map { it.lane }.distinct().size == 3)
    check(graph.last() == FlowEdge(3,3,"Jump",0))
    val dense = flowEdges(listOf(FlowStep("switch", (1..20).associate { "Case $it" to 0 })))
    check(dense.size == 20 && dense.all { it.lane in 0..5 })
 }

 @org.junit.Test fun instructionSearch() {
    val all = SmaliGuide.entries
    check(all.size == 224 && all.distinctBy { it.name }.size == 224)
    check(all.single { it.name == "invoke-virtual" }.example!!.contains("length()I"))
    check(all.single { it.name == "if-eqz" }.matches("branch ZERO 21t"))
    check(all.single { it.name == "move-wide" }.matches("register pairs"))
    check(all.none { it.matches("not-an-opcode") })
 }
}
