import type { Query } from "firebase-admin/firestore";
import { stringValue } from "./message";

const PREVIEW_LIMIT = 100;

/** Count follow documents like the website, even when the preview only contains the first page. */
export async function readFollowSummary(query: Query, peerField: "followerId" | "followingId", viewerId: string) {
  const page = await query.select(peerField).limit(PREVIEW_LIMIT).get();
  const previewIds = [...new Set(page.docs.map((doc) => stringValue(doc.get(peerField))).filter(Boolean))];
  const visible = previewIds.includes(viewerId);
  if (page.size < PREVIEW_LIMIT) {
    return { previewIds, count: page.size, includesViewer: visible };
  }

  // A full page cannot tell us the total or whether the viewer is on a later page.
  const [total, viewerEdge] = await Promise.all([
    query.count().get(),
    visible ? null : query.where(peerField, "==", viewerId).limit(1).get(),
  ]);
  return { previewIds, count: total.data().count, includesViewer: visible || viewerEdge?.empty === false };
}
