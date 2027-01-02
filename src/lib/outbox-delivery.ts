import { confirmedOutcome, openOutbox, OutboxReviewRequired, OutboxTemporaryError, outboxPath, rescheduleOutbox, sealOutbox, transientOutboxStatus, type OutboxOutcome, type OutboxPayload, type StoredOutbox } from "./outbox-core";

type Response = { status: number; data?: unknown };
type Api = (path: string, config: { method: "GET" | "POST" | "DELETE"; data?: unknown }) => Promise<Response>;
export interface OutboxDelivery {
  key: CryptoKey;
  update: (job: StoredOutbox) => Promise<void>;
  remove: (id: string) => Promise<void>;
  api: Api;
  /** `kept`: made with the device list this browser had; the server may refuse it for that. `fresh` asks for a new list. */
  prepare: (payload: OutboxPayload, interactive: boolean, fresh: boolean) => Promise<{ envelope: unknown; payload: OutboxPayload; kept?: boolean }>;
  active: () => boolean;
  now: () => number;
  settled: (job: StoredOutbox, outcome: OutboxOutcome) => void;
}
function code(response: Response): unknown {
  return response.data && typeof response.data === "object" ? (response.data as { code?: unknown }).code : undefined;
}
function failedNotice(response: Response) {
  switch (code(response)) {
    case "DEVICE_REVIEW": return "Recipient devices need review";
    case "INVALID_REPLY": return "The replied-to message is no longer available";
    case "BLOCKED": return "This conversation is blocked";
    case "READ_ONLY_CHAT": return "Only Bliss can send messages.";
    case "CHAT_NOT_FOUND": return "Conversation is unavailable";
    case "OUTBOX_DISABLED": return "Offline sending is disabled on the server";
    case "OUTBOX_ID_CONFLICT": return "Send identity conflict — cancel this queue item";
    default: return "Message not sent";
  }
}

// Call only under the account's exclusive Web Lock. Persist the attempt before
// POST, and always reconcile ambiguous attempts by their operation ID, not text.
export async function deliverOutbox(job: StoredOutbox, deps: OutboxDelivery, interactive = false) {
  const path=outboxPath(job);
  const settle=async(outcome: OutboxOutcome) => {
    await deps.remove(job.id);
    deps.settled(job,outcome);
  };
  const call = async (method: "GET" | "POST" | "DELETE", data?: unknown): Promise<Response> => {
    try { return await deps.api(path,{method,...(data === undefined ? {} : { data })}); }
    catch {return {status:0};}
  };
  const defer=async(notice?:string) => deps.update(rescheduleOutbox(job,deps.now(),notice));
  if (!deps.active()) return;
  if (job.state === "cancelling") {
    if (!job.attempted) { await settle({state:"cancelled"});return; }
    // A timed-out POST can still commit. Only a server cancellation outcome
    // proves that a replay cannot deliver; a sent outcome is not cancellation.
    const res=await call("DELETE");
    const result=confirmedOutcome(res.status,res.data);
    if(result) await settle(result);else await defer("Cancellation not confirmed — waiting to reconnect");
    return;
  }
  if (job.state !== "queued" && !interactive) return;
  if (job.attempted) {
    const res=await call("GET");
    const result=confirmedOutcome(res.status,res.data);
    if(result){await settle(result);return;}
    if(res.status!==404 || code(res)!=="OUTBOX_NOT_FOUND") {
      if(transientOutboxStatus(res.status))await defer();
      else await deps.update({...job,state:"failed",notice:failedNotice(res)});
      return;
    }
  }
  if (!deps.active()) return;
  let payload: OutboxPayload;
  try {payload=await openOutbox(job,deps.key);}
  catch {await deps.update({...job,state:"failed",notice:"Unable to decrypt this local queue item"});return;}
  const send=async(fresh:boolean):Promise<void>=>{
  let prepared: Awaited<ReturnType<OutboxDelivery["prepare"]>>;
  try {prepared=await deps.prepare(payload,interactive,fresh);}
  catch (error) {
    if(error instanceof OutboxReviewRequired)await deps.update({...job,state:"review",notice:error.message});
    else if(error instanceof OutboxTemporaryError)await defer("Waiting for current encryption keys");
    else await deps.update({...job,state:"failed",notice:"Could not prepare an encrypted message"});
    return;
  }
  if(!prepared.envelope) {await deps.update({...job,state:"review",notice:"Encryption required"});return;}
  if(!deps.active())return;
  // Reseal the newly approved recipient snapshot before attempting delivery.
  job=await sealOutbox({...job,state:"queued",notice:undefined,attempted:true},prepared.payload,deps.key);
  await deps.update(job);
  if(!deps.active())return;
  const res=await call("POST",{e2ee:prepared.envelope,...(payload.replyId?{replyId:payload.replyId}:{})});
  const result=confirmedOutcome(res.status,res.data);
  if(result){await settle(result);return;}
  // Refused before anything was stored: the devices changed since this browser last heard. Look again, once.
  if(prepared.kept && !fresh && res.status===409 && code(res)==="DEVICE_REVIEW" && deps.active())return send(true);
  // A malformed success is also ambiguous; reuse the same operation ID.
  if(transientOutboxStatus(res.status)||res.status===200||res.status===201){await defer("Delivery unconfirmed — will check before retrying");return;}
  await deps.update({...job,state:code(res)==="DEVICE_REVIEW"?"review":"failed",notice:failedNotice(res)});
  };
  await send(false);
}
