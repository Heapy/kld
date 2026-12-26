package io.heapy.kld

import java.lang.classfile.*
import java.lang.classfile.instruction.*

internal fun FieldInstruction.isUnit() = opcode() == Opcode.GETSTATIC &&
    owner().asInternalName() == "kotlin/Unit" && name().equalsString("INSTANCE") &&
    type().equalsString("Lkotlin/Unit;")

/**
 * Kotlin sometimes stores the unused result of an inlined use block in a temporary.
 * Accept a direct pop or a store whose value cannot be read. Reject control flow
 * that could re-enter earlier instructions with the temporary still live.
 */
internal fun CodeModel.discardsUnit(occurrence: Int): Boolean {
    val earlier = HashSet<Label>()
    val elements = elementList()
    var index = 0
    var count = 0
    while (index < elements.size) {
        val e = elements[index++]
        if (e is LabelTarget) earlier.add(e.label())
        if (e is FieldInstruction && e.isUnit() && count++ == occurrence) break
    }
    while (index < elements.size && elements[index] !is Instruction) {
        val e = elements[index++]
        if (e is LabelTarget) earlier.add(e.label())
    }
    if (index >= elements.size) return false
    val next = elements[index++]
    if (next is Instruction && next.opcode() == Opcode.POP) return true
    if (next !is StoreInstruction || next.typeKind() != TypeKind.REFERENCE) return false
    if (exceptionHandlers().any { it.handler() in earlier && it.tryEnd() !in earlier }) return false
    while (index < elements.size) {
        when (val e = elements[index++]) {
            is LoadInstruction -> if (e.slot() == next.slot()) return false
            is BranchInstruction -> if (e.target() in earlier) return false
            is TableSwitchInstruction, is LookupSwitchInstruction, is DiscontinuedInstruction -> return false
            else -> continue
        }
    }
    return true
}
