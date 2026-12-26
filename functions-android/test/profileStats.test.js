const assert = require("node:assert/strict");
const { createServer } = require("node:http");
const { createRequire } = require("node:module");
const test = require("node:test");
const { readFollowSummary } = require("../lib/profileStats.js");

function follows(field, ids) {
  return {
    select(key) {
      assert.equal(key, field);
      return this;
    },
    limit(n) {
      const docs = ids.slice(0, n).map((id) => ({ get: (key) => key === field ? id : undefined }));
      return { get: async () => ({ size: docs.length, docs, empty: !docs.length }) };
    },
    where(key, op, value) {
      assert.equal(key, field);
      assert.equal(op, "==");
      return follows(field, ids.filter((id) => id === value));
    },
    count: () => ({ get: async () => ({ data: () => ({ count: ids.length }) }) }),
  };
}

test("a partial page counts follow documents and deduplicates only the preview", async () => {
  const query = follows("followingId", ["a", "a", "b"]);
  query.count = () => assert.fail("a short page already gives the exact count");
  assert.deepEqual(await readFollowSummary(query, "followingId", "b"), {
    previewIds: ["a", "b"], count: 3, includesViewer: true,
  });
});

test("a full preview never caps either total or hides a later viewer edge", async () => {
  for (const field of ["followerId", "followingId"]) {
    const ids = Array.from({ length: 135 }, (_, i) => String(i));
    const query = follows(field, ids);
    const result = await readFollowSummary(query, field, "134");
    assert.equal(result.count, 135);
    assert.equal(result.previewIds.length, 100);
    assert.equal(result.includesViewer, true);
    assert.equal((await readFollowSummary(query, field, "other")).includesViewer, false);
  }
});

test("the Firestore transport can read Cloud Run metadata headers", async (t) => {
  // Exercise the actual dependency chain. A global gaxios v7 override broke gcp-metadata v6.
  const firestore = createRequire(require.resolve("@google-cloud/firestore"));
  const gax = createRequire(firestore.resolve("google-gax"));
  const auth = createRequire(gax.resolve("google-auth-library"));
  const metadata = auth("gcp-metadata");
  const server = createServer((_req, res) => {
    res.writeHead(200, { "Metadata-Flavor": "Google", "Content-Type": "text/plain" });
    res.end("demo-project");
  });
  await new Promise((resolve) => server.listen(0, "127.0.0.1", resolve));
  t.after(() => server.close());
  for (const key of ["GCE_METADATA_HOST", "GCE_METADATA_IP", "NO_PROXY"]) {
    const before = process.env[key];
    t.after(() => { if (before === undefined) delete process.env[key]; else process.env[key] = before; });
    process.env[key] = key === "NO_PROXY" ? "127.0.0.1" : "127.0.0.1:" + server.address().port;
  }
  assert.equal(await metadata.instance("name"), "demo-project");
});
