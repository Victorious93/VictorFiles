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
}