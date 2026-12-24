package ai.victorious.filemanager.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog

internal data class Instruction(val name: String, val format: String, val operands: String,
    val meaning: String, val example: String?) {
    fun matches(query: String): Boolean {
        val text = "$name $format $meaning $operands ${example.orEmpty()}"
        return query.trim().split(' ').all { text.contains(it, ignoreCase = true) }
    }
}

internal object SmaliGuide {
    // Standard non-payload opcodes grouped by format from smali-dexlib2 3.0.9.
    private val formats = mapOf(
        "10x" to "nop return-void",
        "12x" to "move move-wide move-object array-length neg-int not-int neg-long not-long neg-float neg-double int-to-long int-to-float int-to-double long-to-int long-to-float long-to-double float-to-int float-to-long float-to-double double-to-int double-to-long double-to-float int-to-byte int-to-char int-to-short add-int/2addr sub-int/2addr mul-int/2addr div-int/2addr rem-int/2addr and-int/2addr or-int/2addr xor-int/2addr shl-int/2addr shr-int/2addr ushr-int/2addr add-long/2addr sub-long/2addr mul-long/2addr div-long/2addr rem-long/2addr and-long/2addr or-long/2addr xor-long/2addr shl-long/2addr shr-long/2addr ushr-long/2addr add-float/2addr sub-float/2addr mul-float/2addr div-float/2addr rem-float/2addr add-double/2addr sub-double/2addr mul-double/2addr div-double/2addr rem-double/2addr",
        "22x" to "move/from16 move-wide/from16 move-object/from16",
        "32x" to "move/16 move-wide/16 move-object/16",
        "11x" to "move-result move-result-wide move-result-object move-exception return return-wide return-object monitor-enter monitor-exit throw",
        "11n" to "const/4",
        "21s" to "const/16 const-wide/16",
        "31i" to "const const-wide/32",
        "21ih" to "const/high16",
        "51l" to "const-wide",
        "21lh" to "const-wide/high16",
        "21c" to "const-string const-class check-cast new-instance sget sget-wide sget-object sget-boolean sget-byte sget-char sget-short sput sput-wide sput-object sput-boolean sput-byte sput-char sput-short const-method-handle const-method-type",
        "31c" to "const-string/jumbo",
        "22c" to "instance-of new-array iget iget-wide iget-object iget-boolean iget-byte iget-char iget-short iput iput-wide iput-object iput-boolean iput-byte iput-char iput-short",
        "35c" to "filled-new-array invoke-virtual invoke-super invoke-direct invoke-static invoke-interface invoke-custom",
        "3rc" to "filled-new-array/range invoke-virtual/range invoke-super/range invoke-direct/range invoke-static/range invoke-interface/range invoke-custom/range",
        "31t" to "fill-array-data packed-switch sparse-switch",
        "10t" to "goto",
        "20t" to "goto/16",
        "30t" to "goto/32",
        "23x" to "cmpl-float cmpg-float cmpl-double cmpg-double cmp-long aget aget-wide aget-object aget-boolean aget-byte aget-char aget-short aput aput-wide aput-object aput-boolean aput-byte aput-char aput-short add-int sub-int mul-int div-int rem-int and-int or-int xor-int shl-int shr-int ushr-int add-long sub-long mul-long div-long rem-long and-long or-long xor-long shl-long shr-long ushr-long add-float sub-float mul-float div-float rem-float add-double sub-double mul-double div-double rem-double",
        "22t" to "if-eq if-ne if-lt if-ge if-gt if-le",
        "21t" to "if-eqz if-nez if-ltz if-gez if-gtz if-lez",
        "22s" to "add-int/lit16 rsub-int mul-int/lit16 div-int/lit16 rem-int/lit16 and-int/lit16 or-int/lit16 xor-int/lit16",
        "22b" to "add-int/lit8 rsub-int/lit8 mul-int/lit8 div-int/lit8 rem-int/lit8 and-int/lit8 or-int/lit8 xor-int/lit8 shl-int/lit8 shr-int/lit8 ushr-int/lit8",
        "45cc" to "invoke-polymorphic",
        "4rcc" to "invoke-polymorphic/range",
    )

    private val examples = mapOf(
        "const/4" to "v0, 0x1", "const-string" to "v0, \"Hello\"",
        "move" to "v1, v0", "move-result" to "v1", "return" to "v0",
        "if-eqz" to "v0, :empty", "if-ne" to "v0, v1, :different",
        "goto" to ":done", "add-int" to "v0, v1, v2",
        "add-int/lit8" to "v0, v0, 0x1", "array-length" to "v0, v1",
        "aget" to "v0, v1, v2", "aput" to "v0, v1, v2",
        "invoke-virtual" to "{v0}, Ljava/lang/String;->length()I",
        "invoke-static" to "{v0}, Ljava/lang/Math;->abs(I)I",
        "new-instance" to "v0, Ljava/lang/StringBuilder;",
        "new-array" to "v0, v1, [I", "throw" to "v0"
    )

    private fun operands(f: String) = when (f) {
        "10x" -> "No operands"
        "10t","20t","30t" -> "Target label"
        "11x" -> "One 8-bit register"
        "11n" -> "4-bit register, signed 4-bit literal"
        "12x" -> "Two 4-bit registers"
        "22x" -> "8-bit destination, 16-bit source register"
        "32x" -> "Two 16-bit registers"
        "21c","31c" -> "8-bit register, reference"
        "21s","31i","51l","21ih","21lh" -> "8-bit register, literal"
        "21t","31t" -> "8-bit register, target label"
        "22c" -> "Two 4-bit registers, reference"
        "22t" -> "Two 4-bit registers, target label"
        "22b" -> "Two 8-bit registers, signed 8-bit literal"
        "22s" -> "Two 4-bit registers, signed 16-bit literal"
        "23x" -> "Three 8-bit registers"
        "35c","45cc" -> "Up to five 4-bit register words, reference" + if (f == "45cc") ", prototype" else ""
        "3rc","4rcc" -> "Up to 255 consecutive register words, reference" + if (f == "4rcc") ", prototype" else ""
        else -> error("Unknown format $f")
    }

    private fun explain(n: String): String {
        val op = n.substringBefore('/')
        val head = op.substringBefore('-')
        val action = when (head) {
            "nop" -> "No operation."
            "move" -> when {
                op.startsWith("move-result") -> "Capture the preceding call or filled array result immediately."
                op == "move-exception" -> "Read the caught exception at handler entry."
                else -> "Copy the second register into the first."
            }
            "return" -> if (op == "return-void") "Exit without a value." else "Return the register value to the caller."
            "const" -> "Load a constant into the destination register."
            "goto" -> "Jump unconditionally to the target label."
            "if" -> {
                val test = op.drop(3)
                val relation = mapOf("eq" to "equal to", "ne" to "not equal to", "lt" to "less than",
                    "ge" to "greater than or equal to", "gt" to "greater than", "le" to "less than or equal to").getValue(test.take(2))
                "Branch if the first value is $relation " + if (test.endsWith('z')) "zero." else "the second."
            }
            "invoke" -> "Call a ${op.substringAfter('-')} method or call site. Use move-result immediately if consuming a result."
            "aget","aput" -> if (head == "aget") "Read array[index] into the first register." else "Store the first value into array[index]."
            "iget","iput","sget","sput" -> (if (head.endsWith("get")) "Read from " else "Write to ") +
                (if (head.startsWith("i")) "an instance field." else "a static field.")
            "new" -> if (op == "new-array") "Allocate an array with the supplied length." else "Allocate an uninitialized object."
            "array" -> "Read array length into the first register."
            "fill" -> "Initialize a primitive array from a data payload."
            "filled" -> "Create an array from register values. Capture with move-result-object."
            "packed","sparse" -> "Dispatch by integer key. Unmatched keys continue to the next instruction."
            "monitor" -> if (op == "monitor-enter") "Acquire the object lock." else "Release the object lock."
            "throw" -> "Raise the exception in the register."
            "check" -> "Check a reference cast, throwing on incompatible types."
            "instance" -> "Test whether an object belongs to a type. Null yields zero."
            "cmp","cmpl","cmpg" -> "Compare values and write −1, 0 or 1." + when (head) {
                "cmpl" -> " NaN yields −1."
                "cmpg" -> " NaN yields 1."
                else -> ""
            }
            "int","long","float","double" -> "Convert $head to ${op.substringAfter("-to-")}."
            else -> mapOf("add" to "Add", "sub" to "Subtract", "rsub" to "Subtract register from literal",
                "mul" to "Multiply", "div" to "Divide", "rem" to "Compute remainder",
                "and" to "Bitwise AND", "or" to "Bitwise OR", "xor" to "Bitwise exclusive OR",
                "shl" to "Shift left", "shr" to "Arithmetic right shift", "ushr" to "Logical right shift",
                "neg" to "Negate", "not" to "Bitwise complement").getValue(head) + ". Write to the first register."
        }
        return action + when {
            n.endsWith("/2addr") -> " Destination also supplies the left operand."
            "wide" in n -> " Wide values use adjacent register pairs."
            else -> ""
        }
    }

    val entries = formats.flatMap { (format, names) ->
        names.split(' ').map { n -> Instruction(n, format, operands(format), explain(n), examples[n]?.let { "$n $it" }) }
    }.sortedBy { it.name }
}

@Composable
internal fun InstructionGuide(initial: String, close: () -> Unit) {
    var query by remember(initial) { mutableStateOf(initial) }
    val results = remember(query) { SmaliGuide.entries.filter { it.matches(query) }
        .sortedByDescending { it.name.equals(query.trim(), true) } }
    Dialog(onDismissRequest = close) {
        Surface(shape = MaterialTheme.shapes.large) {
            Column(Modifier.fillMaxWidth().fillMaxHeight(.85f).padding(16.dp)) {
                Text("Smali instructions", style = MaterialTheme.typography.titleLarge)
                OutlinedTextField(query, { query = it.take(80) }, singleLine = true,
                    label = { Text("Opcode, meaning or format") })
                Row {
                    TextButton({ query = "" }) { Text("All · ${results.size} found") }
                    TextButton(close) { Text("Close") }
                }
                Text("Register bits describe index limits. Long and double values occupy pairs.", style = MaterialTheme.typography.labelSmall)
                key(query) {
                    LazyColumn {
                        items(results, key = { it.name }) { entry ->
                            HorizontalDivider(Modifier.padding(vertical = 10.dp))
                            Text("${entry.name}  ·  ${entry.format}", color = MaterialTheme.colorScheme.primary)
                            Text(entry.meaning)
                            Text(entry.operands, style = MaterialTheme.typography.bodySmall)
                            entry.example?.let { Text(it, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace) }
                        }
                    }
                }
            }
        }
    }
}
