// reports/{rid}: members write, admin reads / handles
import { describe, it, before, beforeEach, after } from 'node:test';
import { setupEnv, db, seed, seedUsers, assertSucceeds, assertFails, ALICE, BOB, CARL, ADMIN } from './helpers.mjs';

let env;
before(async () => { env = await setupEnv(); });
after(async () => { await env.cleanup(); });
beforeEach(async () => {
  await env.clearFirestore();
  await seedUsers(env);
  await seed(env, (f) => f.doc('reports/r1').set(report(BOB)));
});

function report(reporterId) {
  return { targetType: 'POST', targetId: 'p1', reporterId, reason: 'Contenu inapproprié', status: 'OPEN', createdAt: 1, updatedAt: 1 };
}

describe('reports', () => {
  it('member reports as itself', async () => {
    await assertSucceeds(db(env, ALICE).doc('reports/r2').set(report(ALICE)));
  });
  it('cannot report as someone else; anonymous cannot report', async () => {
    await assertFails(db(env, ALICE).doc('reports/r3').set(report(BOB)));
    await assertFails(db(env, null).doc('reports/r3').set(report(ALICE)));
  });
  it('banned member cannot report', async () => {
    await assertFails(db(env, CARL).doc('reports/r4').set(report(CARL)));
  });
  it('members (even the reporter) cannot read or handle reports', async () => {
    await assertFails(db(env, BOB).doc('reports/r1').get());
    await assertFails(db(env, BOB).collection('reports').where('reporterId', '==', BOB).get());
    await assertFails(db(env, BOB).doc('reports/r1').update({ status: 'DONE' }));
    await assertFails(db(env, BOB).doc('reports/r1').delete());
  });
  it('admin reads the queue, handles and deletes a report', async () => {
    const f = db(env, ADMIN);
    await assertSucceeds(f.collection('reports').get());
    await assertSucceeds(f.collection('reports').where('status', '==', 'OPEN').get());
    await assertSucceeds(f.doc('reports/r1').update({ status: 'DONE', updatedAt: 2 }));
    await assertSucceeds(f.doc('reports/r1').delete());
  });
  it('unknown collections are denied to everyone', async () => {
    await assertFails(db(env, ADMIN).doc('secrets/x').get());
    await assertFails(db(env, ALICE).doc('secrets/x').set({ a: 1 }));
  });
});
