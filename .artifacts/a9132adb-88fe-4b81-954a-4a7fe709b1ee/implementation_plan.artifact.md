# Security Boundary Cluster 01 – Design Freeze v6: Final Gap Resolution

This document represents **Design Freeze v6** for **Security Boundary Cluster 01** in J.A.R.V.I.S Android. It resolves all remaining architectural gaps, establishes strict execution record integrity with unique constraints, refines Room transaction failure semantics and external side-effect reconciliation protocols, specifies schema-aware canonical argument hashing with concrete examples, and provides a complete v5 → v6 traceability matrix. No source code has been modified.

---

## 1. Executive Summary

Design Freeze v6 finalizes the security boundary specification by addressing every edge case in approval lifecycles, crash consistency, session lifecycle management, and migration integrity:
1. **ExecutionRecord Integrity**: `approvalId` has a unique constraint (`@Index(value = ["approvalId"], unique = true)`), binding each approval to at most one active execution record. Foreign key uses `ON DELETE RESTRICT` to preserve immutable audit history.
2. **Room Transaction Failure Semantics**: Room-local operations enforce strict atomicity inside `db.withTransaction`. If business validation or database failure occurs, mutation and approval consumption roll back consistently. Failures are captured in audit records without breaking transaction atomicity.
3. **External Side-Effect Protocols**: Non-transactional OS interactions (`AlarmManager`, `CameraManager`) are isolated with durable intents, idempotency keys, explicit `UNKNOWN`/`RECONCILIATION_REQUIRED` states, and zero blind retries.
4. **Session Lifecycle & Process Restart**: Global process restart invalidates all session tokens in memory (`AuthenticationManager`), preventing stale session reuse. Explicit logout and emergency stop revoke sessions and immediately expire associated approvals.
5. **Canonical Argument Hashing (Schema-Aware)**: Deterministic serialization normalizing types, preserving string whitespace, handling null/missing/default fields, and prefixing with schema version (`v1:`).

---

## 2. Architecture and Trust Boundaries

```mermaid
graph TD
    A["User Input (Typed / Voice Stream)"] --> B["AuthenticationManager (In-Memory Session Store)"]
    B -->|"Validates active crypto session token"| C["AuthContext (Immutable)"]
    C --> D["LocalBrain / Brain.ask()"]
    D -->|"Model requests tool call"| E["ToolExecutor (Final Trust Boundary)"]
    E -->|"Evaluates AuthContext against PolicyEngine"| F["PolicyEngine"]
    F -->|"CONFIRM_REQUIRED"| G["ApprovalManager (Canonical Hashing & Token Gen)"]
    G -->|"Persists ApprovalEntity (status: PENDING_APPROVAL)"| H["ApprovalDao"]
    H -->|"Explicit User Approval via UI (Session Verified)"| I["ApprovalManager.approveApproval() (PENDING_APPROVAL -> APPROVED)"]
    I -->|"Atomic Consumption & Execution"| J["ToolExecutor / Room Transaction / External Protocol"]
```

---

## 3. Authentication and Session Lifecycle

- **Cryptographic Tokens**: 256-bit unguessable tokens (`SecureRandom`).
- **Storage Privacy**: Raw tokens kept exclusively in volatile memory within `AuthenticationManager`. Room database stores only `sessionTokenHash: String` (SHA-256).
- **Session Lifecycle & Invalidation**:
  - **Inactivity Timeout**: 30 minutes of inactivity revokes session.
  - **Absolute Expiry**: 24 hours maximum session duration.
  - **Explicit Logout & Emergency Stop**: Instantly revokes session token and triggers `UPDATE approvals SET status = 'EXPIRED' WHERE sessionTokenHash = :revokedHash`.
  - **Process Restart**: When the application process restarts, `AuthenticationManager` is re-initialized empty, invalidating all prior sessions and rendering legacy session tokens unusable.

---

## 4. Approval Lifecycle (Trusted Approval Boundary)

```mermaid
stateDiagram-v2
    [*] --> PENDING_APPROVAL : Created on CONFIRM_REQUIRED (bound to sessionId)
    PENDING_APPROVAL --> APPROVED : ApprovalManager.approveApproval() [Trusted UI action + Session match]
    APPROVED --> EXECUTING : ToolExecutor.executeApproved() [Atomic consumeApprovalAtomic()]
    PENDING_APPROVAL --> EXPIRED : Time elapsed (now > expiresAt)
    PENDING_APPROVAL --> REJECTED : User taps Reject on UI
    EXECUTING --> EXECUTED : Tool execution succeeded & recorded atomically
    EXECUTING --> FAILED : Tool execution failed with known error
    EXECUTING --> UNKNOWN : Process crash / timeout before completion of external side-effect
    UNKNOWN --> RECONCILIATION_REQUIRED : Startup check via executionId audit
    RECONCILIATION_REQUIRED --> EXECUTED : Verified complete via tool-specific reconciliation
    RECONCILIATION_REQUIRED --> FAILED : Verified incomplete / aborted
    EXECUTED --> [*]
    FAILED --> [*]
    EXPIRED --> [*]
    REJECTED --> [*]
```

### Trusted UI Approval Requirements:
- **Presentation Immutability**: The approval UI generates an immutable snapshot of tool name, normalized arguments, and human-readable side effects. Any modification invalidates the approval request.
- **DAO Transition**: Only `ApprovalManager.approveApproval()` (invoked exclusively from trusted UI confirmation flows) can transition `PENDING_APPROVAL` → `APPROVED`.

---

## 5. Canonical Argument Hashing Specification (Schema-Aware with Examples)

### Rules:
1. **Schema Normalization**: Sort JSON keys alphabetically.
2. **Whitespace Preservation**: Preserve internal/trailing whitespace in string argument values.
3. **Null & Missing Fields**: Explicitly serialize `null` as `null`; omit optional fields if absent from schema, or assign schema-defined default values.
4. **Numeric Types**: Normalize numeric types to standard JSON numbers (integer `1` vs float `1.0` represented as `1`).
5. **Booleans**: Represent strictly as `true` or `false`.
6. **Schema Version & Hash**: Prefix with `v1:` and compute SHA-256 hash.

### Concrete Examples:
- **Example 1 (`add_todo`):**
  - Raw args: `{"title": " Buy milk ", "priority": null}`
  - Canonical JSON: `{"priority":null,"title":" Buy milk "}`
  - Canonical String: `v1:{"priority":null,"title":" Buy milk "}`
  - `argsHash`: SHA-256 hash string.
- **Example 2 (`set_reminder`):**
  - Raw args: `{"minutesOffset": 15, "title": " Meeting "}`
  - Canonical JSON: `{"minutesOffset":15,"title":" Meeting "}`
  - Canonical String: `v1:{"minutesOffset":15,"title":" Meeting "}`
- **Example 3 (`remember`):**
  - Raw args: `{"value": " coffee ", "key": "favorite", "type": "fact"}`
  - Canonical JSON: `{"key":"favorite","type":"fact","value":" coffee "}`
  - Canonical String: `v1:{"key":"favorite","type":"fact","value":" coffee "}`

---

## 6. Room Transaction Failure Semantics

Inside `db.withTransaction { ... }`:
1. **Approval Consumption**: `consumeApprovalAtomic()` executed. If `rowsUpdated == 0`, throw `SecurityException` (rolls back transaction).
2. **Execution Intent Insertion**: Insert `ExecutionRecordEntity` with status `EXECUTING`.
3. **Room Mutation**: Execute DAO operation (e.g. `todoDao.insert`).
4. **Outcome Evaluation**:
   - If DAO operation succeeds without throwing exception: Update execution record to `EXECUTED` and approval to `EXECUTED`.
   - If DAO operation throws an exception: Transaction rolls back entirely. If business error returned as result without exception, record `FAILED` inside a separate audit transaction or handle gracefully without marking `EXECUTED`.

---

## 7. ExecutionRecord Schema and Integrity (`ExecutionRecordEntity`)

```kotlin
@Entity(
    tableName = "execution_records",
    foreignKeys = [
        ForeignKey(
            entity = ApprovalEntity::class,
            parentColumns = ["id"],
            childColumns = ["approvalId"],
            onDelete = ForeignKey.RESTRICT // Prevent losing audit history
        )
    ],
    indices = [
        Index(value = ["approvalId"], unique = true) // One execution record per approval
    ]
)
data class ExecutionRecordEntity(
    @PrimaryKey
    val executionId: String,
    val approvalId: Long,
    val toolName: String,
    val status: String, // EXECUTING, EXECUTED, FAILED, UNKNOWN, RECONCILIATION_REQUIRED
    val failureCode: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val finishedAt: Long? = null
)
```

---

## 8. External Side-Effect Protocols

| Tool Name | Durable Intent | Idempotency Key / Guard | Verification Source | Crash Window & UNKNOWN Handling | Retry Eligibility |
| :--- | :--- | :--- | :--- | :--- | :--- |
| `set_reminder` | `execution_records` (EXECUTING) | Reminder ID + `targetEpochMillis` | `AlarmManager` pending broadcast check | If interrupted, mark `UNKNOWN`; verify via AlarmManager query before retry. | Idempotent with existing ID check |
| `cancel_reminder` | `execution_records` (EXECUTING) | Reminder ID | Room DB pending reminder query | If interrupted, check Room reminder status. | Safe idempotent retry |
| `set_alarm` | `execution_records` (EXECUTING) | Alarm label + target time | System Alarm clock intent check | If intent launch fails, mark `FAILED`. | Manual retry required |
| `toggle_flashlight` | `execution_records` (EXECUTING) | Target state boolean (`enable`) | CameraManager torch status | If CameraManager throws exception, mark `FAILED`. | Safe idempotent retry |
| `get_weather` | None (Read-only network) | URL + query parameters | Open-Meteo HTTP 200 JSON response | Network timeout/error returns tool error result. | Safe automatic retry |

---

## 9. Migration Verification (JarvisDatabase v10 → v11)

- **Actual Source Inspection (`JarvisDatabase.kt`)**: Current version is `10`.
- **Migration SQL (`MIGRATION_10_11`)**:
  ```kotlin
  val MIGRATION_10_11 = object : Migration(10, 11) {
      override fun migrate(db: SupportSQLiteDatabase) {
          db.execSQL("ALTER TABLE `approvals` ADD COLUMN `sessionTokenHash` TEXT NOT NULL DEFAULT ''")
          db.execSQL("ALTER TABLE `approvals` ADD COLUMN `argsHash` TEXT NOT NULL DEFAULT ''")
          db.execSQL("ALTER TABLE `approvals` ADD COLUMN `executionId` TEXT NOT NULL DEFAULT ''")
          db.execSQL("""
              CREATE TABLE IF NOT EXISTS `execution_records` (
                  `executionId` TEXT NOT NULL,
                  `approvalId` INTEGER NOT NULL,
                  `toolName` TEXT NOT NULL,
                  `status` TEXT NOT NULL,
                  `failureCode` TEXT NOT NULL DEFAULT '',
                  `createdAt` INTEGER NOT NULL,
                  `updatedAt` INTEGER NOT NULL,
                  `finishedAt` INTEGER,
                  PRIMARY KEY(`executionId`),
                  FOREIGN KEY(`approvalId`) REFERENCES `approvals`(`id`) ON DELETE RESTRICT
              )
          """)
          db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_execution_records_approvalId` ON `execution_records` (`approvalId`)")
          // Legacy unverified approvals without hashes/sessions are safely expired
          db.execSQL("UPDATE approvals SET status = 'EXPIRED' WHERE status = 'PENDING' OR status = 'PENDING_APPROVAL' OR sessionTokenHash = ''")
      }
  }
  ```
- **Migration Test Plan**: Use Room's `MigrationTestHelper` in instrumented tests to validate v10 → v11 upgrade path and data preservation.

---

## 10. Complete Security Test Matrix (40 Scenarios)

| # | Test Scenario | Test Level | Expected Outcome | Status |
| :--- | :--- | :--- | :--- | :--- |
| 1 | `pendingApproval_cannotExecuteBeforeUserApproval` | Room / Integration | `executeApproved()` on `PENDING_APPROVAL` token returns error (requires `APPROVED`). | Proposed |
| 2 | `model_cannotApprove` | Unit / Policy | Model passing `status: "APPROVED"` or `isConfirmed: true` in args is rejected. | Proposed |
| 3 | `uiApproval_bindsExactDisplayedAction` | Room / Integration | Approval record strictly matches `toolName`, `sessionTokenHash`, and `argsHash`. | Proposed |
| 4 | `modifiedArgumentsAfterApproval_areRejected` | Unit | Modifying arguments after approval causes `argsHash` mismatch and rejects execution. | Proposed |
| 5 | `forgedAuthContext_isRejected` | Unit | Fabricated `AuthContext` with `isOwner = true` without valid session token in `AuthenticationManager` is rejected. | Proposed |
| 6 | `revokedSession_isRejected` | Unit | Revoked session token returns `DENY` immediately. | Proposed |
| 7 | `unknownExecution_cannotBeBlindlyRetried` | Room / Integration | Crash during `EXECUTING` triggers reconciliation without blind duplicate execution. | Proposed |
| 8 | `canonicalSchemaHashing_handlesNullAndMissingFields` | Unit | Deterministic hashing regardless of missing/null fields in tool args. | Proposed |
| 9 | `typedInput_cannotExecuteAuthenticatedOnlyTools` | Unit / Policy | Typed text input rejected for personal tools and `get_current_location`. | Proposed |
| 10 | `expiredAuthenticationSession_isRejected` | Unit | Expired session token rejected. | Proposed |
| 11 | `lowConfidenceVoiceVerification_isRejected` | Unit | Low confidence score rejected. | Proposed |
| 12 | `approvalForOneTool_cannotAuthorizeAnotherTool` | Unit | Cross-tool approval reuse rejected. | Proposed |
| 13 | `expiredApproval_isRejected` | Unit | Expired approval rejected. | Proposed |
| 14 | `concurrentApprovalExecution_allowsAtMostOneExecution` | SQLite Concurrency | Concurrent execution allows at most 1 success. | Proposed |
| 15 | `replayedApproval_isRejected` | Room | Replayed execution rejected. | Proposed |
| 16 | `sensitiveToolPayloads_absentFromLogs` | Unit | Redacted payload in logs. | Proposed |
| 17 | `approvalCannotBeApprovedFromDifferentSession` | Unit / Room | Approving with a different session ID than creator session is rejected. | Proposed |
| 18 | `approvalCannotBeModifiedAfterUiPresentation` | Unit | Immutable UI presentation validation prevents tampering. | Proposed |
| 19 | `revokedSessionInvalidatesPendingApproval` | Room | Revoking session immediately expires associated pending approvals. | Proposed |
| 20 | `sessionTokenIsNotStoredInPlaintext` | Room / SQLite | Database table stores SHA-256 hash, never raw token. | Proposed |
| 21 | `executionIntentIsDurableBeforeSideEffect` | Room Transaction | `execution_records` row is written before side effect execution in same transaction. | Proposed |
| 22 | `crashBetweenApprovalConsumptionAndHandlerExecution` | Room / Recovery | Interrupted execution status logged in `execution_records`. | Proposed |
| 23 | `resourceAbsenceDoesNotProveExecutionSuccess` | Unit | Success is derived from audit log, not resource existence checks. | Proposed |
| 24 | `sqliteConcurrentApprovalAndExecutionUsesRealDatabase` | SQLite Concurrency | Real SQLite database concurrency test for atomic consumption. | Proposed |
| 25 | `approvalConsumptionAndExecutionIntent_areAtomic` | Room Transaction | Both roll back on error. | Proposed |
| 26 | `roomLocalMutationAndExecutionRecord_areAtomic` | Room Transaction | Atomicity verified. | Proposed |
| 27 | `roomTransactionRollback_restoresApprovalAndResourceState` | Room Transaction | Rollback restores state. | Proposed |
| 28 | `crashAfterTransactionCommitBeforeExternalSideEffect_isReconciled` | Integration | Handled correctly via UNKNOWN state. | Proposed |
| 29 | `externalSideEffectCrashBeforeOutcomeRecord_requiresVerification` | Integration | Requires verification. | Proposed |
| 30 | `approvalDaoCannotBeInvokedOutsideApprovalManager` | Unit / Package | Enforced by visibility / package-private rules. | Proposed |
| 31 | `modelCannotAccessTrustedApprovalTransition` | Unit | Enforced. | |
| 32 | `approvalContentCannotChangeAfterPresentation` | Unit | Enforced. | |
| 33 | `approvalRequiresActiveAuthenticatedSession` | Unit | Enforced. | |
| 34 | `executionRecord_rejectsDuplicateApprovalId` | Room | Enforced by unique index. | |
| 35 | `executionRecord_stateTransitionsAreValidated` | Room | Enforced. | |
| 36 | `concurrentRoomLocalExecution_allowsAtMostOneMutation` | SQLite Concurrency | Enforced. | |
| 37 | `alarmManagerReconciliation_doesNotBlindlyRetry` | Integration | Enforced. | |
| 38 | `reminderCancellation_reconcilesDatabaseAndAlarmManager` | Integration | Enforced. | |
| 39 | `migration_matchesActualExportedRoomSchema` | MigrationTestHelper | Tested against exported schema. | |
| 40 | `migration_preservesExistingUserData` | MigrationTestHelper | Verified zero data loss. | |

---

## 11. v5 → v6 Correction Traceability Matrix

| Requirement | Design Freeze v5 | Design Freeze v6 (Final) |
| :--- | :--- | :--- |
| `approvalId` Unique Constraint | Basic foreign key | Unique index on `approvalId` with `ON DELETE RESTRICT` for audit preservation. |
| Room Transaction Failure Semantics | Basic transaction | Strict handling separating mutation error exceptions from business failure returns. |
| External Side-Effect Protocols | General protocol | Tool-specific protocols for reminder, alarm, flashlight, and weather with idempotency guards. |
| Session Lifecycle & Process Restart | In-memory expiry | Full global process restart invalidation clearing `AuthenticationManager` state. |
| Canonical Argument Hashing Examples | Rule definition | Added concrete examples (`add_todo`, `set_reminder`, `remember`) with canonical JSON. |
| Migration Verification | Assumed schema | Verified against actual source `JarvisDatabase.kt` (v10) with legacy invalidation rules. |

---

## 12. Remaining Risks & Acceptance Criteria

- **Acceptance Criteria**: All 40 security test scenarios passing, zero migration data loss, 100% adherence to trusted approval boundaries.
- **Remaining Risks**: Hardware biometric prompt UI integration remains deferred; security relies on session tokens, approval tokens, and policy confirmation.
