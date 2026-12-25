package com.diegonmarcos.superapp.aiengine;

import com.diegonmarcos.superapp.aiengine.IAiEngineCallback;
import android.os.ParcelFileDescriptor;

/**
 * Cloud SuperIntel's AI engines, as one binder: which providers there are, which models each runs, a streamed
 * chat, a cancel and the cost so far. SuperIntel performs every request with its own backends, so an API key
 * never leaves Account / SuperIntel: no client sends or receives one.
 *
 * ROWS, NOT PARCELABLES. Providers and models cross as tab-separated Strings (ProviderInfo / ModelInfo in the
 * module): read by position, a longer row is tolerated. Fields of a provider row: id, label, kind
 * (gateway|openrouter|claude-cli|local), health (up|down|unknown|nokey), default model, detail.
 * Fields of a model row: id, name, group, contextLength, pricePrompt, priceCompletion, note (prices are the
 * raw per-token USD strings of OpenRouter's catalogue, "" = none).
 *
 * NEVER NULL, NEVER AN EXCEPTION. An unreadable catalogue is an empty list, a refused request a sentence.
 *
 * BLOCKING. providers() and models() may touch the network (health probe, catalogue refresh): the platform runs
 * them on a binder pool thread, the CALLER's thread waits. Never call on a main thread. chat() and install() return at once.
 *
 * REQUEST JSON of chat() (keys the engine reads, unknown ones ignored):
 *   id        caller-chosen request id, the handle of cancel() (required)
 *   provider  a providers() id (required)
 *   mode      the gateway agent mode (X-Agent-Mode) for a gateway / claude-cli provider; "" = none
 *   model     the model id as the backend takes it; "" = the backend's own
 *   messages  OpenAI-style [{role, content}], content a string or the usual content-part array (required)
 *   effort    reasoning effort (low|medium|high|max); "" = none
 *   headers   extra gateway request headers (the optimisation toggles); only the gateway takes them
 *
 * METHOD ORDER IS THE WIRE FORMAT. Transaction codes are assigned by declaration order, so a method may only
 * ever be APPENDED. v1 is the first six; v2 (#2217 A3, plan 8.3) appends the five specialist methods after usage().
 *
 * v2, the LOCAL MODEL API (IPC only; Cloud SI opens no network listener). Specialists are the small models this phone
 * runs itself when the C3 ML Routing gateway is off. Row fields of specialists(): id, label, tier (lite|tiny), task,
 * state (ready|installed|not_installed), bytes, runtime (builtin|onnx|trained), licence.
 * route() takes the gateway's POST /v1/route envelope {task, payload, options} and answers the gateway's body:
 * {task, result, route_taken:"device:si", latency_ms, cost_usd:0, request_id}, or {error:{type, message}} with the
 * gateway's error types (bad_request, unknown_task, expert_not_installed, blocked_pii, internal).
 */
interface IAiEngine {

    /** The contract version this server speaks (1). A client newer than the server asks before using an appended method. */
    int version();

    /** Every engine provider SuperIntel can run, one row each, with its live health. */
    String[] providers();

    /** The models of provider [providerId]: OpenRouter's catalogue, the gateway's modes and models. Empty when unknown. */
    String[] models(in String providerId);

    /**
     * Start the chat described by [requestJson] and stream it through [callback]. Answers "" when the request was
     * accepted (the stream follows), else a readable reason (bad request, unknown provider) and NO callback is made.
     */
    String chat(in String requestJson, IAiEngineCallback callback);

    /** Stop the running chat [requestId]; its callback gets onError("cancelled"). A no-op for an unknown id. */
    void cancel(in String requestId);

    /** What the engines have cost so far, one JSON object (periods, totals per provider and model). "{}" when nothing was metered. */
    String usage();

    // ---- v2 (#2217 A3): appended, never reordered ----

    /** Every device specialist with its state on this phone, one row each. Never blocks on the network. */
    String[] specialists();

    /** One specialist call, the gateway's /v1/route envelope in and its answer out. #2336 (v3): the C3 ML Routing gateway
     *  first (mesh, then public), this phone when no gateway road answers or options.policy is "local". BLOCKING, binder thread. */
    String route(in String requestJson);

    /** route() for a large payload (image, audio) read from [input]; the envelope names the task. */
    String routeFd(in String requestJson, in ParcelFileDescriptor input);

    /** Install [specialistId] (a specialist or, from v3, a local ML lib id; download, verify, quota): "" = started, progress lines on onChunk, then onDone / onError. */
    String install(in String specialistId, IAiEngineCallback progress);

    /** Remove [specialistId]'s files: "" = removed, else why not. */
    String uninstall(in String specialistId);

    // ---- v3 (#2336): the ML catalogue. Cloud SI is the phone's ML router: appended, never reordered ----

    /** Every row of the fleet ML catalogue with its state on this phone, one row each: id, label, tier, category, kind
     *  (gateway-expert|local-lib|build-time|reference), task, state, bytes, runs on, package. Never asks the gateway. */
    String[] list();

    /** The list() row of [id]; "" when the catalogue has none. */
    String status(in String id);
}
