package at.daschmidt.backrestwidget

import org.json.JSONObject

/**
 * Maintenance tasks Backrest runs on a repository (`v1.Backrest/DoRepoTask`).
 * Backrest only queues them and answers right away, except [UNLOCK], which
 * runs immediately. [warning] is shown before starting.
 */
enum class RepoTask(val wire: String, val label: String, val warning: String) {
    INDEX(
        "TASK_INDEX_SNAPSHOTS", "Snapshots neu einlesen",
        "Liest die Snapshot-Liste des Repositorys neu ein, z. B. nach Änderungen außerhalb von Backrest.",
    ),
    STATS(
        "TASK_STATS", "Statistik berechnen",
        "Berechnet die Größe des Repositorys neu.",
    ),
    CHECK(
        "TASK_CHECK", "Prüfen (check)",
        "Prüft die Struktur des Repositorys. Kann bei großen oder entfernten Repositorys länger dauern.",
    ),
    FORGET(
        "TASK_FORGET", "Alte Snapshots entfernen (forget)",
        "Entfernt Snapshots nach der Aufbewahrungsregel des Repositorys. Das lässt sich nicht rückgängig machen.",
    ),
    PRUNE(
        "TASK_PRUNE", "Speicher freigeben (prune)",
        "Löscht Daten, die kein Snapshot mehr braucht. Dauert lange, das Repository ist so lange gesperrt.",
    ),
    UNLOCK(
        "TASK_UNLOCK", "Sperre aufheben (unlock)",
        "Entfernt alte restic-Sperren. Nur ausführen, wenn gerade nichts auf dieses Repository zugreift – " +
            "sonst kann ein laufender Vorgang das Repository beschädigen.",
    ),
    ;

    /** Tasks that delete data or can disturb running operations get an extra confirmation. */
    val destructive: Boolean get() = this == FORGET || this == PRUNE || this == UNLOCK

    companion object {
        fun requestBody(repoId: String, task: RepoTask): JSONObject =
            JSONObject().put("repoId", repoId).put("task", task.wire)

        /** Operation ID from a ScheduleTaskResponse; int64 arrives as string, 0 when none was created. */
        fun operationId(response: JSONObject): Long =
            response.opt("operationId")?.toString()?.toLongOrNull() ?: 0L

        fun resultMessage(repoId: String, task: RepoTask, operationId: Long): String = when {
            task == UNLOCK -> "Sperre von „$repoId“ aufgehoben"
            operationId > 0 -> "${task.label} für „$repoId“ eingereiht"
            else -> "${task.label} für „$repoId“ angefordert"
        }
    }
}
