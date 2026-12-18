// friendships/{a_b}
import { describe, it, before, beforeEach, after } from 'node:test';
import { setupEnv, db, seed, seedUsers, assertSucceeds, assertFails, ALICE, BOB, CARL, ADMIN, DEMO } from './helpers.mjs';

let env;
before(async () => { env = await setupEnv(); });
after(async () => { await env.cleanup(); });
beforeEach(async () => {
  await env.clearFirestore();
  await seedUsers(env);
  await seed(env, async (f) => {
    await f.doc('friendships/alice_carl').set({ users: [ALICE, CARL], requesterId: ALICE, status: 'ACCEPTED', updatedAt: 1 });
  });
});

const request = (from, users) => ({ users, requesterId: from, status: 'PENDING', updatedAt: 1 });

describe('friendships: create', () => {
  it('member sends a request (sorted id, PENDING)', async () => {
    await assertSucceeds(db(env, ALICE).doc('friendships/alice_bob').set(request(ALICE, [ALICE, BOB])));
  });
  it('id must match the sorted users', async () => {
    await assertFails(db(env, ALICE).doc('friendships/bob_alice').set(request(ALICE, [ALICE, BOB])));
  });
  it('cannot create an ACCEPTED friendship or on behalf of someone else', async () => {
    await assertFails(db(env, ALICE).doc('friendships/alice_bob').set({ ...request(ALICE, [ALICE, BOB]), status: 'ACCEPTED' }));
    await assertFails(db(env, ALICE).doc('friendships/alice_bob').set(request(BOB, [ALICE, BOB])));
    await assertFails(db(env, ADMIN).doc('friendships/alice_bob').set(request(ALICE, [ALICE, BOB])));
  });
  it('banned member cannot send a request', async () => {
    await assertFails(db(env, CARL).doc('friendships/bob_carl').set(request(CARL, [BOB, CARL])));
  });
  it('anonymous cannot create', async () => {
    await assertFails(db(env, null).doc('friendships/alice_bob').set(request(ALICE, [ALICE, BOB])));
  });
  it('demo account creates ACCEPTED friendships with demo_ users only', async () => {
    await assertSucceeds(db(env, DEMO).doc('friendships/demo_friend_1_membre1').set(
      { users: ['demo_friend_1', DEMO], requesterId: 'demo_friend_1', status: 'ACCEPTED', updatedAt: 1 }));
    await assertFails(db(env, DEMO).doc('friendships/alice_membre1').set(
      { users: [ALICE, DEMO], requesterId: ALICE, status: 'ACCEPTED', updatedAt: 1 }));
  });
});

describe('friendships: accept / read / delete', () => {
  beforeEach(async () => {
    await seed(env, (f) => f.doc('friendships/alice_bob').set(request(ALICE, [ALICE, BOB])));
  });
  it('the receiver accepts', async () => {
    await assertSucceeds(db(env, BOB).doc('friendships/alice_bob').update({ status: 'ACCEPTED', updatedAt: 2 }));
  });
  it('the requester cannot accept its own request', async () => {
    await assertFails(db(env, ALICE).doc('friendships/alice_bob').update({ status: 'ACCEPTED', updatedAt: 2 }));
  });
  it('accept cannot touch other fields', async () => {
    await assertFails(db(env, BOB).doc('friendships/alice_bob').update({ status: 'ACCEPTED', requesterId: BOB }));
  });
  it('list query users array-contains me', async () => {
    await assertSucceeds(db(env, ALICE).collection('friendships').where('users', 'array-contains', ALICE).get());
  });
  it('unconstrained list is refused', async () => {
    await assertFails(db(env, ALICE).collection('friendships').get());
  });
  it('a third party cannot read, missing doc get is allowed', async () => {
    await assertFails(db(env, ADMIN).doc('friendships/alice_bob').get());
    await assertSucceeds(db(env, ADMIN).doc('friendships/admin1_bob').get());
  });
  it('anonymous cannot read', async () => {
    await assertFails(db(env, null).doc('friendships/alice_bob').get());
  });
  it('a member declines / unfriends; a third party cannot', async () => {
    await assertFails(db(env, ADMIN).doc('friendships/alice_bob').delete());
    await assertSucceeds(db(env, BOB).doc('friendships/alice_bob').delete());
  });
  it('banned member cannot delete its friendship', async () => {
    await assertFails(db(env, CARL).doc('friendships/alice_carl').delete());
  });
});
