# Implicit State Audit — SplitSignal

**Date:** 2026-12-02  
**Scope:** `core/domain`, `composeApp` presentation layer  
**Method:** Static invariant analysis of mutable fields, coroutine lifecycles, persisted-vs-in-memory state, and read-modify-write sequences. No production code was modified for this report. No automated tests were run for this report.

---

## Executive summary

This audit looked for correctness properties that the type system does **not** enforce and that are easy to break as the app evolves: fields that must move together, coroutine jobs whose lifetime must match a game/session, balances that must never go negative, persisted models that must not replay history, and messages that must stay attached to the peer who sent them.

**16 findings** were identified:

| Severity | Count | IDs |
|---|---:|---|
| Critical | 1 | ISB-01 |
| High | 4 | ISB-02, ISB-03, ISB-04, ISB-05 |
| Medium | 6 | ISB-06, ISB-07, ISB-08, ISB-09, ISB-10, ISB-11 |
| Low / design gap | 5 | ISB-12, ISB-13, ISB-14, ISB-15, ISB-16 |

The most damaging bugs are:

1. **Block Stack can never fall again after a restart following game over** (ISB-01).
2. **The daily streak can increment on every consecutive solo solve** (ISB-02).
3. **ML models replay the same telemetry history on every launch**, inflating the learned state (ISB-03).
4. **Incoming chat messages can be stored in the wrong peer's conversation** (ISB-04).
5. **Game/session observers can outlive their engine and double-record rewards** (ISB-05).

---

## Invariant catalog

These are the properties the code intends to preserve. Each finding below violates one or more of them.

| ID | Invariant |
|---|---|
| I1 | For a live Block Stack session, the gravity loop is running unless the engine has been disposed. |
| I2 | `streakDays` never decreases and increases at most once per calendar day. |
| I3 | `coins` and `hintTokens` never go negative; a purchase either debits exactly once or does not happen. |
| I4 | Every telemetry record contributes to an ML model at most once, across process restarts. |
| I5 | `ChatMessageRecord.peerUserId == SyncPacket.ChatTextMessage.senderId`. |
| I6 | A chat message is only rendered in the conversation of its actual sender. |
| I7 | Exactly one observer set exists per active game session; disposed engines have zero live collectors. |
| I8 | A completed solve updates all derived progression counters atomically; the returned reward matches committed state. |
| I9 | LAN presence is broadcast iff `privacy != PRIVATE && isNearbyScanning && canHostLan && hostPort > 0`. |
| I10 | A game-invite response and the launched game use the transport/role on which the invite arrived. |
| I11 | A persisted outgoing chat message has an explicit delivery state (queued / sent / failed). |
| I12 | A file transfer in `TRANSFERRING` has a live worker; cancellation stops the worker and notifies the peer. |
| I13 | Daily flags roll over at local midnight. |
| I14 | Telemetry records are not discarded before a durable write succeeds. |

---

## Findings

### ISB-01 — Critical: Block Stack restart leaves gravity dead after game over

**Location:** `core/domain/src/commonMain/kotlin/com/splitsignal/core/domain/BlockStackEngine.kt`
- `startLoop()` — lines ~150–159
- `restart()` — lines ~187–204
- `spawnNextPiece()` game-over branch — lines ~456–467

**Invariant violated:** I1.

**What happens**

```kotlin
// spawnNextPiece(), on top-out:
loopJob?.cancel()          // gravity stops permanently

// restart():
_state.value = BlockStackGameState(...)  // isGameOver = false
refillBagIfNeeded()
spawnNextPiece()
// BUG: loopJob is never relaunched
```

`restart()` resets the board and spawns a new piece, but the coroutine that calls `tick()` was cancelled when the previous game topped out. The new game therefore has a piece, an active state, and `isGameOver = false`, but no gravity. Nothing in the UI calls `tick()` directly, so the piece never falls and the player must restart the whole screen.

**Counterexample**

1. Play Block Stack until a spawned piece cannot be placed → `isGameOver = true`, `loopJob` cancelled.
2. Tap restart → `restart(newSeed)` runs.
3. Observe `state.isGameOver == false`, `activePiece != null`.
4. Advance real time → `elapsedSeconds` stays `0`, `activePiece.row` never changes.

**Fix direction**

- Store `autoStartLoop` on the engine.
- In `restart()`, after `spawnNextPiece()`, call `startLoop()` when `autoStartLoop && scope != null`.
- Optionally add a `disposed` flag so restart-after-dispose cannot resurrect a loop.
- Add a regression test that drives the engine to game over, calls `restart`, advances virtual time, and asserts the piece falls or `elapsedSeconds` advances.

---

### ISB-02 — High: Streak increments on every consecutive solo/non-daily solve

**Location:** `core/domain/src/commonMain/kotlin/com/splitsignal/core/domain/ProgressionStore.kt`
- `recordSolve()` — lines ~250–251 and ~280
- `recordModeSolve()` — lines ~353–355 and ~390

**Invariant violated:** I2.

**What happens**

`recordSolve()`:

```kotlin
val streakExtended = !current.dailyCompletedToday
val newStreakDays = if (streakExtended) current.streakDays + 1 else current.streakDays
...
_state.update { state ->
    state.copy(
        streakDays = newStreakDays,
        dailyCompletedToday = state.dailyCompletedToday || isDailySprint,
        ...
    )
}
```

A non-daily solve extends the streak but does **not** set `dailyCompletedToday`. Therefore the next non-daily solve also sees `dailyCompletedToday == false` and extends again.

`recordModeSolve()` has the same shape:

```kotlin
val streakExtended = workoutJustCompleted ||
    (!isDailyStep && !current.dailyCompletedToday && current.dailyStepsCompleted == 0)
```

With `dailyStepsCompleted == 0`, repeated solo clears keep extending the streak.

**Counterexample**

```kotlin
val store = ProgressionStore()          // streakDays = 0
store.recordSolve(nonDaily, ...)        // streakDays = 1, streakExtended = true
store.recordSolve(nonDaily, ...)        // streakDays = 2, streakExtended = true  ← wrong
store.recordModeSolve(CROSS_MATH, ...)  // streakDays = 3                      ← wrong
```

**Root cause**

`dailyCompletedToday` is overloaded. It means both “the streak has already been extended today” and “the daily workout / daily sprint is complete.” Only the latter is ever set for daily content, so solo plays never latch the “already extended” bit.

**Fix direction**

- Add a distinct `streakExtendedToday: Boolean` to `ProgressionState`.
- Use it (not `dailyCompletedToday`) for the streak guard.
- Set it whenever the streak is extended.
- Keep `dailyCompletedToday` for Daily Sprint / 4-step workout completion and for the bandit’s `dailyCompletedToday` context.
- Gate `workoutJustCompleted` on `!streakExtendedToday` so completing the workout after a solo solve cannot double-extend.
- Add a regression test with two consecutive non-daily solves and one daily-workout completion.

---

### ISB-03 — High: ML models replay the same telemetry history on every launch

**Location:**
- `core/domain/src/commonMain/kotlin/com/splitsignal/core/domain/ml/FlowDifficultyRegressor.kt` — `hydrate()` lines ~73–84, `updateInternal()` lines ~147–156
- `core/domain/src/commonMain/kotlin/com/splitsignal/core/domain/ml/IntentBanditEngine.kt` — `hydrate()` lines ~107–121
- `composeApp/src/commonMain/kotlin/com/splitsignal/app/presentation/SplitSignalStateHolder.kt` — lines ~412–417

**Invariant violated:** I4.

**What happens**

Both models persist their learned state (`ml_flow_regressor_v1`, `ml_intent_bandit_v1`) and then, on every process start, call `hydrate()` with the last 50 telemetry rows:

```kotlin
val history = telemetryBuffer.queryRecent(limit = 50)
flowRegressor.hydrate(history)
intentBandit.hydrate(history)
```

`hydrate()` applies every row unconditionally. On the next launch the same rows are applied again on top of the already-persisted state. The flow regressor re-applies gradient steps; the bandit re-adds Beta pseudo-counts. Over several launches the models drift and become overconfident about old sessions.

**Secondary issue (ISB-03b):** `FlowDifficultyRegressor.hydrate()` sorts records oldest-to-newest, but `IntentBanditEngine.hydrate()` uses the caller’s order. `queryRecent()` returns newest-first, so the bandit learns the history in reverse chronological order. The result is order-dependent and not reproducible.

**Counterexample**

1. Launch app with 50 rows in telemetry.
2. `FlowDifficultyRegressor` sample count becomes 50; persisted.
3. Relaunch with the same 50 rows.
4. Sample count becomes 100 for the same 50 events.
5. Bandit `alpha`/`beta` inflate similarly.

**Fix direction**

- Persist a processed-record-id set (or a monotonically increasing watermark) per model.
- `hydrate()` filters to IDs not yet processed, then records them.
- `update()` (the online path) must also mark its record ID as processed so a later hydrate does not replay it.
- Cap the stored ID set to the telemetry retention size (500) to bound growth.
- Sort records oldest-to-newest in both models before applying.
- Add a test: hydrate the same list twice and assert model state is unchanged after the second call; construct a fresh instance with the same storage and assert no double-apply.

---

### ISB-04 — High: Incoming chat messages are attributed to the active peer, not the sender

**Location:** `core/domain/src/commonMain/kotlin/com/splitsignal/core/domain/ChatSessionManager.kt` — `handleIncomingChatMessage()` lines ~512–537

**Invariant violated:** I5, I6.

**What happens**

```kotlin
val activePeerId = _uiState.value.activePeer?.userId
val peerUserId = activePeerId ?: packet.senderId   // ← wrong when a third peer sends
val record = ChatMessageRecord(peerUserId = peerUserId, senderId = packet.senderId, ...)
identityStore.appendChatMessage(record)
```

If the user is chatting with Alice and a message arrives from Bob (for example through the social-host forwarding path, which forwards every incoming host packet while a client socket is active), the record is stored under **Alice’s** `peerUserId`. Alice’s thread shows a message from Bob’s sender ID; Bob’s thread never receives it.

**Counterexample**

1. Open chat with Alice (`activePeer = Alice`).
2. Deliver `ChatTextMessage(senderId = Bob, text = "hi")` to `onIncomingPacket`.
3. Read `identityStore.getChatHistory(Alice)` → contains Bob’s message.
4. Read `identityStore.getChatHistory(Bob)` → empty.

**Fix direction**

- Set `peerUserId = packet.senderId` unconditionally.
- Only refresh `uiState.messages` (and clear `peerIsTyping`) when `activePeer?.userId == packet.senderId`.
- Keep the no-active-peer behaviour explicit (either ignore for display, or refresh only if the sheet is showing that peer).
- Add a test with two peers and an active chat on one of them.

---

### ISB-05 — High: Session observers are not reset; Triathlon observers leak

**Location:** `composeApp/src/commonMain/kotlin/com/splitsignal/app/presentation/SplitSignalStateHolder.kt`
- `observeActiveSession()` — lines ~2792–2812
- `advanceTriathlonRound()` — lines ~3492–3521
- `disposeCurrentSession()` — lines ~3577–3633

**Invariant violated:** I7.

**What happens**

`observeActiveSession()` assigns:

```kotlin
sessionJob = scope.launch { ... }
```

without cancelling the previous `sessionJob`. Every current caller happens to call `disposeCurrentSession()` first, so the bug is currently masked, but the invariant is not enforced. Any future path that calls `observeActiveSession()` twice will create a second collector set. Reward recording is transition-based inside those collectors (`!prevSolved && state.isSolved`), so **both** collectors observe the same transition and both call `recordModeSolve()` — a double reward and double telemetry row.

Separately, `advanceTriathlonRound()` launches untracked observers:

```kotlin
scope.launch {
    when (nextType) {
        MEMORY_MATRIX -> activeMemoryMatrixEngine?.let { observeMemoryMatrixState(it) }
        CROSS_MATH -> activeCrossMathEngine?.let { observeCrossMathState(it) }
        else -> Unit
    }
}
```

Those jobs are not stored anywhere. `disposeCurrentSession()` cancels `sessionJob` and disposes engines, but the `MutableStateFlow` inside a disposed engine never completes, so the collector coroutine remains alive and retains the old engine and callbacks.

**Counterexample**

- Call `observeActiveSession()` twice for the same solved-capable engine → one solve triggers two `recordModeSolve()` calls and two telemetry rows.
- Complete Triathlon rounds 0→1→2, then leave the game → old round observers remain subscribed.

**Fix direction**

- Cancel `sessionJob` at the top of `observeActiveSession()`.
- Add a `roundObserverJob` (or list) for Triathlon round observers.
- Cancel it in `disposeCurrentSession()` and before `advanceTriathlonRound()` creates the next observer.
- Ensure cancelling the current round observer from inside its own collect does not cancel the newly launched one (launch the replacement in `scope`, then cancel the old job, or use a separate supervisor).
- Add a test using a real `TestScope` and a stub engine if the state holder is made testable; otherwise add an internal observer-count diagnostic.

---

### ISB-06 — Medium: ProgressionStore read-modify-write operations are not atomic

**Location:** `core/domain/src/commonMain/kotlin/com/splitsignal/core/domain/ProgressionStore.kt`
- `recordGridFitLevelClear()` — lines ~186–200
- `buyStreakFreeze()` — lines ~428–438
- `buyHintToken()` — lines ~443–453
- `buyOrSelectTheme()` — lines ~458–473
- `consumeHintToken()` — lines ~478–485

**Invariant violated:** I3 (and I8 for the Grid Fit path).

**What happens**

Every purchase does:

```kotlin
val current = _state.value
if (current.coins < COST) return false
_state.update { it.copy(coins = it.coins - COST) }
```

The check and the debit are two separate operations. If two calls interleave, both can pass the check. Because the update subtracts from the *latest* state, the second debit can drive `coins` negative:

```text
coins = 40
call A reads 40 -> passes
call B reads 40 -> passes
A updates coins = 0
B updates coins = -40
```

`consumeHintToken()` can similarly push `hintTokens` below zero. `recordGridFitLevelClear()` additionally writes to storage **inside** `_state.update` and reads the captured stale `current`, so a CAS retry would repeat the side effect and could clobber a concurrent level update.

**Current exposure:** the app’s main scope is Compose’s single-threaded scope today, so ordinary UI calls are sequential. This is a latent invariant bug: any engine/collector moved to `Dispatchers.Default`, or any future multi-window/worker caller, exposes it immediately.

**Fix direction**

- Use `MutableStateFlow.updateAndGet` and re-check affordability inside the lambda.
- Capture success in a local flag; the final CAS attempt determines the returned value.
- Move persistence outside the update lambda and persist the returned state.
- For `recordGridFitLevelClear`, compute from the lambda’s `state` argument, then persist after the update.
- Add property-style tests: repeated random purchase/consume sequences never produce negative balances; a purchase at exactly the price succeeds once and fails thereafter.

---

### ISB-07 — Medium: Solve recording uses a stale snapshot and overwrites concurrent fields

**Location:** `core/domain/src/commonMain/kotlin/com/splitsignal/core/domain/ProgressionStore.kt`
- `recordSolve()` — lines ~218–291
- `recordModeSolve()` — lines ~326–402

**Invariant violated:** I8.

**What happens**

Both functions read `val current = _state.value` up front, compute `newStreakDays`, `newElo`, and other derived values, then write those values inside `_state.update`. If two solves interleave:

- both compute `newStreakDays` from the same base → the second write overwrites the first increment;
- both compute `newElo` from the same base → one Elo delta is lost;
- the returned `SolveRewardBreakdown` describes the stale computation, not the committed state.

**Fix direction**

- Move all state-dependent computation inside `updateAndGet`.
- Capture `streakExtended`, `newStreakDays`, `newElo`, and the final tier for the return value.
- Build `scorecardText` after the commit, from captured committed values.
- Alternatively, serialize these methods behind a `Mutex` if the domain layer prefers a simpler mental model.
- Add a concurrency test with `runTest` + `Dispatchers.Default` and two simultaneous solves; assert `solvedCount == 2` and the returned rewards match the delta in state.

---

### ISB-08 — Medium: Presence broadcast can stay stale on early return

**Location:** `composeApp/src/commonMain/kotlin/com/splitsignal/app/presentation/SplitSignalStateHolder.kt` — `refreshPeerPresence()` lines ~2160–2184

**Invariant violated:** I9.

**What happens**

```kotlin
if (identity.privacyMode == PRIVATE || !state.isNearbyScanning) {
    lanDiscovery.stopPeerPresence()
    return
}
if (!canHostLan || socialHostPort <= 0) return   // ← stops nothing
```

If presence was already broadcasting and the host port becomes `0` (rebind, host regeneration, failed bind) or `canHostLan` is false, the function returns without stopping the previous presence packet. Peers keep seeing the stale `ONLINE` / `IN_GAME` status.

**Fix direction**

- Call `lanDiscovery.stopPeerPresence()` before the `!canHostLan || socialHostPort <= 0` return.
- Consider making presence state a single derived `StateFlow` instead of a side-effecting refresh function.
- Add a fake `LanDiscovery` test recording `startPeerPresence` / `stopPeerPresence` calls.

---

### ISB-09 — Medium: Game invite acceptance can choose the wrong transport and role

**Location:** `composeApp/src/commonMain/kotlin/com/splitsignal/app/presentation/SplitSignalStateHolder.kt`
- `acceptGameInvite()` — lines ~971–986
- host forwarding — lines ~2136–2158
- `duelPeer()` — lines ~893–966

**Invariant violated:** I10.

**What happens**

```kotlin
val transport: SyncTransport? = socialClientTransport ?: socialHostTransport
val isHostSide = socialClientTransport == null
```

The transport is chosen from global state, not from the transport that delivered the invite. If a chat client socket is open with peer B while peer C sends a `GameInvite` to our social host, `socialClientTransport` is non-null, so the response and game launch go to B’s socket and this device plays the client role. C (the challenger) also launches as the client side, so the roles collide or the game runs on the wrong socket.

**Fix direction**

- When a `GameInvite` is observed, capture the source transport and `isHostSide` alongside the pending invite.
- Host forwarding (`startSocialHostAndPresence`) knows the source is the host transport.
- The client-bound collector knows the source is the client transport.
- `acceptGameInvite()` consumes the captured source; clear it on accept/decline/hub.
- Add a two-peer test where a third peer challenges while a chat client socket is open.

---

### ISB-10 — Medium: Chat messages are persisted as delivered with no live transport

**Location:** `core/domain/src/commonMain/kotlin/com/splitsignal/core/domain/ChatSessionManager.kt` — `sendChatMessage()` lines ~227–258

**Invariant violated:** I11.

**What happens**

```kotlin
identityStore.appendChatMessage(record)
_uiState.update { it.copy(messages = identityStore.getChatHistory(peer.userId)) }
activeTransport?.send(packet)   // silently does nothing if null/disconnected
```

The message is written to history and shown before (and regardless of) delivery. If the transport is closed, the user sees a normal sent bubble and the peer never receives it. There is no failed/queued state and no retry.

**Fix direction**

- Add a delivery state to outgoing messages (`QUEUED`, `SENT`, `FAILED`) or a separate outbox.
- Only append as `SENT` after `send` returns; otherwise mark `QUEUED`/`FAILED`.
- Surface the state in `DirectChatSheet`.
- At minimum, check `activeTransport?.connectionState?.value == CONNECTED` before persisting a “sent” message.

---

### ISB-11 — Medium: File transfers can stick in `TRANSFERRING` with no worker

**Location:** `core/domain/src/commonMain/kotlin/com/splitsignal/core/domain/ChatSessionManager.kt`
- `respondToFileOffer()` — lines ~382–439
- `handleIncomingFileDecision()` — lines ~615–664
- `cancelTransfer()` — lines ~444–449

**Invariant violated:** I12.

**What happens**

- `respondToFileOffer(accept = true)` sets status to `TRANSFERRING`, then returns if `fileTransferTransport == null` or `activePeer == null`. No download coroutine exists, so the row stays `TRANSFERRING` forever.
- `handleIncomingFileDecision` has the same pattern: sets `TRANSFERRING`, then returns if the file handle, transport, or peer is missing.
- The download/send coroutines are launched with `scope.launch` and are not stored. `cancelTransfer()` updates the row to `CANCELLED` but cannot cancel the worker and does not notify the peer. Progress callbacks keep arriving and update bytes on a cancelled transfer.
- `offerFile` sets `savedPath = file.id` for an outgoing item; that is a local handle ID, not a saved path.

**Fix direction**

- Validate prerequisites **before** transitioning to `TRANSFERRING`; on failure set `FAILED` with a reason.
- Store transfer jobs in a `MutableMap<String, Job>` keyed by `transferId`.
- `cancelTransfer()` cancels the job, unregisters the file, sends a cancel/decision packet, and only then marks `CANCELLED`.
- Add transfer-state tests with a fake `FileTransferTransport` that never completes.

---

### ISB-12 — Low: Existing-friend FriendRequest is not acknowledged

**Location:** `core/domain/src/commonMain/kotlin/com/splitsignal/core/domain/ChatSessionManager.kt` — `handleIncomingFriendRequest()` lines ~544–561

**Invariant violated:** friendship handshake termination.

**What happens**

```kotlin
if (identityStore.isFriend(packet.fromUserId)) {
    identityStore.addOrUpdateFriend(packet.fromUserId, packet.fromName, nowMsProvider())
    return   // no FriendAccept sent
}
```

If the peer is already a friend and retries a request (for example because the previous accept was lost), we update their record and return without acknowledging. The requester’s `outgoingFriendRequestIds` stays populated forever and the UI can keep showing a pending request.

**Fix direction**

- Send `FriendAccept` idempotently in this branch (or reply with a dedicated “already friends” ack).
- Add a test: pre-add the friend, deliver `FriendRequest`, assert `FriendAccept` is emitted and the sender’s outgoing set clears.

---

### ISB-13 — Low / design gap: No daily rollover clock

**Location:** `core/domain/src/commonMain/kotlin/com/splitsignal/core/domain/ProgressionStore.kt` (whole file)

**Invariant violated:** I13.

**What happens**

`dailyCompletedToday`, `dailyStepsCompleted`, and `streakDays` have no date/epoch-day field and no reset logic. If the app stays alive across midnight, the previous day’s flags remain. The user cannot extend the streak on the new day, and the bandit keeps hiding the Daily Workout arm because `dailyCompletedToday` is still `true`.

Progression is also almost entirely in-memory: only Grid Fit level/stars are persisted. A process restart resets streak, coins, XP, Elo, and hint tokens while Grid Fit progress survives.

**Fix direction**

- Inject a clock (`() -> Long`) and persist `lastActiveEpochDay`.
- On every state read/update, roll over daily fields when the epoch day changes.
- Decide whether a missed day breaks the streak or consumes a Streak Freeze.
- Persist `ProgressionState` with a schema version (or document that progression is intentionally ephemeral in this build).

---

### ISB-14 — Low: Telemetry flush clears RAM before the durable write succeeds

**Location:** `core/domain/src/commonMain/kotlin/com/splitsignal/core/domain/telemetry/TelemetryBufferStore.kt` — `flush()` lines ~68–77

**Invariant violated:** I14.

**What happens**

```kotlin
val batch = bufferMutex.withLock {
    if (ramBuffer.isEmpty()) return
    val snapshot = ramBuffer.toList()
    ramBuffer.clear()          // ← cleared first
    snapshot
}
table.insertBatch(batch)      // ← if this throws, batch is gone
```

If `LocalStorageProvider.writeText` throws (disk full, permission, serialization failure), the batch has already been removed from RAM and is lost. There is no retry path.

**Fix direction**

- Clear the RAM buffer only after `insertBatch` succeeds.
- On failure, re-enqueue the batch (respecting the RAM cap) or leave it in place and return a failure result.
- Add a `LocalStorageProvider` fake that throws on write and assert the records remain buffered.

---

### ISB-15 — Low / design gap: Progression state is not persisted (except Grid Fit)

**Location:** `core/domain/src/commonMain/kotlin/com/splitsignal/core/domain/ProgressionStore.kt`

**Invariant violated:** user-visible continuity of progression.

**What happens**

`loadGridFitProgress` reads only `grid_fit_series_progress.json`. Streak, coins, XP, Elo, trophies, themes, hint tokens, and daily-workout progress are never serialized. Restarting the app silently resets them. This is likely intentional for a demo build, but it is an implicit assumption that is easy to forget when adding persistence later.

**Fix direction**

- Persist `ProgressionState` under a versioned key, or add an explicit `// DEMO: progression is session-scoped` note at the class level.
- If persisting, run migrations and keep the Grid Fit snapshot for backward compatibility.

---

### ISB-16 — Low: Failed duel connect leaves chat state bound to a dead transport

**Location:** `composeApp/src/commonMain/kotlin/com/splitsignal/app/presentation/SplitSignalStateHolder.kt` — `duelPeer()` lines ~893–966

**What happens**

On connect failure:

```kotlin
if (state != TransportConnectionState.CONNECTED) {
    pendingOutgoingInvite = null
    responseJob.cancel()
    return@launch
}
```

The newly created client is not closed, `socialClientTransport` still points at it, and `chatSessionManager` still has it bound as the active transport. The chat sheet may show the peer as active with a dead socket until another chat action replaces it.

**Fix direction**

- On failure, close the client, clear `socialClientTransport`, and rebind the social host transport (or call `closeSession()` when the sheet is not open).
- Add a fake transport test for the failed-connect path.

---

## Non-issues checked (to avoid re-auditing)

These were inspected and found sound:

- `SudokuRaceEngine.restart()` resets `sabotageRng` and clears `creditedCells` (`resetBoard`).
- `BattleshipEngine.resetWithSeed()` reseeds `aiRng` and rebuilds fleets.
- `MindsnapEngine`, `MemoryMatrixEngine`, `CrossMathEngine`, `MathMazeEngine`, and `KenKenEngine` restart their timers in `restart()`.
- `GridFitEngine.loadLevel()` can reuse the existing timer loop because the loop reads the current state each tick and only increments while `!isSolved`.
- `SessionTelemetryTable.insertBatch()` deduplicates by ID, caps at 500 rows, and rebuilds the mode index under a mutex.
- `ChatSessionManager.bindTransport()` cancels previous packet/state jobs before binding a new transport.
- `UserIdentityStore.appendChatMessage()` deduplicates by `messageId`.

---

## Recommended fix order

1. **ISB-01** — user-visible game freeze; smallest change.
2. **ISB-02** — user-visible progression corruption; add `streakExtendedToday`.
3. **ISB-03** — model correctness across launches; add hydration watermark/ID set.
4. **ISB-04** — data corruption in chat history; one-line attribution fix plus test.
5. **ISB-05** — double rewards/leaks; lifecycle fix.
6. **ISB-06 / ISB-07** — atomic progression updates.
7. **ISB-09 / ISB-10 / ISB-11** — networking and transfer state machines.
8. **ISB-08 / ISB-12 / ISB-14 / ISB-16** — defensive fixes.
9. **ISB-13 / ISB-15** — product decision: persist progression and add daily rollover.

---

## Suggested regression/property tests

| Finding | Test |
|---|---|
| ISB-01 | Drive to game over, `restart`, advance virtual time, assert piece moves / elapsed increases. |
| ISB-02 | Two non-daily solves extend the streak once; daily workout after a solo solve does not extend twice. |
| ISB-03 | Hydrate the same list twice → state unchanged; fresh instance with same storage does not re-apply. |
| ISB-04 | Active peer A, receive message from B → B’s history grows, A’s does not. |
| ISB-05 | Two solve transitions with duplicate observers → exactly one reward/telemetry row. |
| ISB-06 | Random purchase/consume sequences → `coins >= 0`, `hintTokens >= 0`; exact-price purchase succeeds once. |
| ISB-07 | Concurrent solves → `solvedCount` and returned deltas match committed state. |
| ISB-08 | Fake discovery → presence starts, port becomes 0, presence stops. |
| ISB-09 | Third peer invites while chat client open → response/game use the inviting transport. |
| ISB-10 | Send with closed transport → message is not marked sent. |
| ISB-11 | Accept offer without transport → `FAILED`, not `TRANSFERRING`; cancel stops worker. |
| ISB-12 | FriendRequest from existing friend → FriendAccept emitted. |
| ISB-13 | Advance clock across midnight → daily flags reset, streak logic correct. |
| ISB-14 | Storage write throws → records remain buffered. |
| ISB-16 | Failed connect → transport closed and chat state cleared. |

---

## Notes

- This report is static-analysis output. No production source files were modified.
- Line numbers are approximate and refer to the working tree at the time of the audit.
- `ProgressionStore` and the ML models are the highest-leverage places to add invariant tests because they combine persistence, derived counters, and cross-session state.
