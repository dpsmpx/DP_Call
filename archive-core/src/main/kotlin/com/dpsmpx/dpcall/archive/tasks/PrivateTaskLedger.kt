// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive.tasks

import java.io.*
import java.time.LocalDate
import java.time.LocalTime
import java.util.UUID

/** Encrypted ledger payload, not a notification or external task provider.
 * DP Clock's TaskRules and TaskHistory remain authoritative for task semantics. */
data class PrivateTaskLedger(val tasks: List<CallTask> = emptyList(), val marks: List<TaskMark> = emptyList()) {
    init {
        require(tasks.size <= 20_000 && marks.size <= 200_000)
        val byId = tasks.associateBy { it.task.id }
        require(byId.size == tasks.size)
        val markIds = HashSet<String>()
        for (m in marks) {
            require(UUID.fromString(m.id).toString() == m.id && markIds.add(m.id))
            require(byId[m.taskId]?.task?.permanent == true && m.at >= 0)
        }
        for (row in tasks) {
            val t = row.task
            require(UUID.fromString(t.id).toString() == t.id)
            require(t.title.isNotBlank() && t.title.length <= Task.MAX_TITLE && t.note.length <= Task.MAX_NOTE)
            require(t.createdAt >= 0 && (t.doneAt == null || t.doneAt >= 0) && t.done == (t.doneAt != null))
            require(t.reminder == null || t.reminder in TaskRules.REMINDERS)
            require(t.remindAfterDays == null || t.remindAfterDays in TaskHistory.AFTER_DAYS)
            require(t.date != null || (t.time == null && t.reminder == null && t.repeat == TaskRepeat.None))
            require(!t.permanent || (!t.done && t.date == null && t.repeat == TaskRepeat.None))
            require(t.nudged == null || t.nudged >= 0)
            require(TaskRepeat.decode(t.repeat.code) == t.repeat)
            var parent = t.parentId
            val visited = hashSetOf(t.id)
            while (parent != null) {
                val p = byId[parent] ?: throw IllegalArgumentException("Unknown parent")
                require(visited.add(parent) && visited.size <= TaskTree.MAX_DEPTH+1)
                parent = p.task.parentId
            }
        }
    }

    fun add(row: CallTask): PrivateTaskLedger {
        require(tasks.none { it.task.id == row.task.id })
        return copy(tasks=tasks+row)
    }
    fun edit(id: String, draft: TaskDraft, kind: CallTaskKind): PrivateTaskLedger {
        val old=tasks.single { it.task.id==id }
        require(old.task.permanent==draft.permanent || marks.none{it.taskId==id})
        val replacement=old.copy(task=draft.applyTo(old.task),kind=kind)
        return copy(tasks=tasks.map{if(it.task.id==id) replacement else it})
    }
    fun complete(id: String, today: LocalDate, now: Long): PrivateTaskLedger {
        val row = tasks.single { it.task.id == id }
        if (row.task.done) return this
        if (row.task.permanent) return copy(marks=marks+TaskMark(UUID.randomUUID().toString(),id,now))
        return copy(tasks=tasks.map { if (it.task.id == id) it.copy(task=TaskRules.complete(it.task,today,now)) else it })
    }
    fun reopen(id: String): PrivateTaskLedger {
        val row = tasks.single { it.task.id == id }
        require(!row.task.permanent)
        return copy(tasks=tasks.map { if (it.task.id == id) it.copy(task=it.task.copy(done=false,doneAt=null)) else it })
    }
    fun remove(id: String): PrivateTaskLedger {
        require(tasks.any { it.task.id == id } && tasks.none { it.task.parentId == id })
        return copy(tasks=tasks.filterNot { it.task.id == id },marks=marks.filterNot { it.taskId == id })
    }
    fun search(query: String, includeDone: Boolean = false, sort: TaskSort = TaskSort.DUE,
               kind: CallTaskKind? = null): List<CallTask> =
        tasks.filter { (kind == null || it.kind == kind) && (includeDone || !it.task.done) && TaskTree.matches(it.task,query) }
            .sortedWith(compareBy<CallTask,Task>(TaskTree.order(sort,marks.groupBy{it.taskId}.mapValues{(_,rows)->rows.maxOf{it.at}})) { it.task })
}

/** Bounded, versioned binary codec; all data is encrypted by EncryptedArchiveStore. */
internal object PrivateTaskCodec {
    const val MAX_BYTES = 16*1024*1024
    fun write(ledger: PrivateTaskLedger, output: OutputStream) {
        val out = DataOutputStream(output)
        // V3 reserves the new kind. Retain the old wire version for existing ledgers.
        val version=when {
            ledger.tasks.any{it.kind==CallTaskKind.OPEN_QUESTION} -> 3
            ledger.tasks.any{it.sourceFingerprint!=null} -> 2
            else -> 1
        }
        out.writeInt(version)
        out.writeInt(ledger.tasks.size)
        fun optional(s: String?) { out.writeBoolean(s != null); s?.let(out::writeUTF) }
        fun number(n: Long?) { out.writeBoolean(n != null); n?.let(out::writeLong) }
        for (row in ledger.tasks) {
            val t = row.task
            out.writeUTF(t.id); out.writeUTF(t.title); out.writeUTF(t.note)
            optional(t.date?.toString()); optional(t.time?.toString()); number(t.reminder?.toLong())
            out.writeUTF(t.repeat.code); out.writeBoolean(t.done); number(t.doneAt); out.writeLong(t.createdAt)
            out.writeBoolean(t.permanent); optional(t.parentId); out.writeUTF(t.difficulty.name); out.writeUTF(t.urgency.name)
            out.writeBoolean(t.remindLate); number(t.remindAfterDays?.toLong()); number(t.nudged)
            out.writeUTF(row.kind.name)
            out.writeBoolean(row.evidence != null)
            row.evidence?.let { out.writeUTF(it.recordingId.toString()); out.writeLong(it.startMs); out.writeLong(it.endMs) }
            if(version>=2)optional(row.sourceFingerprint)
        }
        out.writeInt(ledger.marks.size)
        for (mark in ledger.marks) { out.writeUTF(mark.id); out.writeUTF(mark.taskId); out.writeLong(mark.at) }
        out.flush()
    }

    fun read(input: InputStream): PrivateTaskLedger {
        val d = DataInputStream(input)
        val version=d.readInt()
        if(version !in 1..3)throw IOException("Unsupported task ledger")
        fun optional(): String? = if (d.readBoolean()) d.readUTF() else null
        fun number(): Long? = if (d.readBoolean()) d.readLong() else null
        fun int(): Int? = number()?.let { Math.toIntExact(it) }
        val count = d.readInt()
        if (count !in 0..20_000) throw IOException("Invalid task count")
        val tasks = List(count) {
            val id=d.readUTF(); val title=d.readUTF(); val note=d.readUTF()
            val date=optional()?.let(LocalDate::parse); val time=optional()?.let(LocalTime::parse); val reminder=int()
            val code=d.readUTF(); val repeat=TaskRepeat.decode(code)
            if (repeat.code!=code) throw IOException("Invalid repeat")
            val task=Task(id,title,note,date,time,reminder,repeat,d.readBoolean(),number(),d.readLong(),
                d.readBoolean(),optional(),TaskLevel.valueOf(d.readUTF()),TaskLevel.valueOf(d.readUTF()),d.readBoolean(),int(),number())
            val kind=CallTaskKind.valueOf(d.readUTF())
            require(version>=3 || kind!=CallTaskKind.OPEN_QUESTION)
            val evidence=if (d.readBoolean()) TaskEvidence(UUID.fromString(d.readUTF()),d.readLong(),d.readLong()) else null
            CallTask(task,kind,evidence,if(version>=2)optional() else null)
        }
        val markCount=d.readInt()
        if (markCount !in 0..200_000) throw IOException("Invalid mark count")
        val marks=List(markCount) { TaskMark(d.readUTF(),d.readUTF(),d.readLong()) }
        if (d.read()!=-1) throw IOException("Trailing task data")
        return PrivateTaskLedger(tasks,marks)
    }
}
