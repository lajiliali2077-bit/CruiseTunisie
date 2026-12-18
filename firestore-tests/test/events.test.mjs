// events/{eid}: shapes, list queries exactly as EventRepo.readableQueries / RemoteListeners, join/leave, moderation
import { describe, it, before, beforeEach, after } from 'node:test';
import {
  setupEnv, db, seed, seedUsers, sortie, carMeet, assertSucceeds, assertFails, FV,
  ALICE, BOB, CARL, ADMIN, DEMO,
} from './helpers.mjs';

let env;
before(async () => { env = await setupEnv(); });
after(async () => { await env.cleanup(); });
beforeEach(async () => {
  await env.clearFirestore();
  await seedUsers(env); // alice.groupIds = [g1, g3]
  await seed(env, async (f) => {
    await f.doc('events/pub').set(sortie());
    await f.doc('events/full').set(sortie({ capacity: 2, participantIds: [BOB, CARL] }));
    await f.doc('events/grp1').set(carMeet({ visibility: 'GROUPS', groupIds: ['g1'] }));
    await f.doc('events/grp13').set(sortie({ visibility: 'GROUPS', groupIds: ['g3', 'g9'] }));
    await f.doc('events/grp2').set(sortie({ visibility: 'GROUPS', groupIds: ['g2'] }));
    await f.doc('events/part').set(sortie({ visibility: 'GROUPS', groupIds: ['g2'], participantIds: [BOB, ALICE] }));
    await f.doc('events/mine').set(sortie({ visibility: 'GROUPS', groupIds: ['g2'], organizerId: ALICE, participantIds: [ALICE] }));
  });
});

describe('events: create shapes', () => {
  it('SORTIE with a destination', async () => {
    await assertSucceeds(db(env, ALICE).doc('events/e1').set(sortie({ organizerId: ALICE, participantIds: [ALICE] })));
  });
  it('SORTIE without destination is refused', async () => {
    await assertFails(db(env, ALICE).doc('events/e1').set(sortie({ organizerId: ALICE, destination: null })));
  });
  it('CAR_MEET: single point, no waypoints / destination / route', async () => {
    await assertSucceeds(db(env, ALICE).doc('events/e2').set(carMeet({ organizerId: ALICE, participantIds: [ALICE] })));
  });
  it('CAR_MEET with waypoints, destination or route is refused', async () => {
    const f = db(env, ALICE);
    await assertFails(f.doc('events/e3').set(carMeet({ organizerId: ALICE, waypoints: [{ lat: 1, lng: 1, label: 'x', kind: 'PHOTO' }] })));
    await assertFails(f.doc('events/e3').set(carMeet({ organizerId: ALICE, destination: { lat: 1, lng: 1, label: 'x' } })));
    await assertFails(f.doc('events/e3').set(carMeet({ organizerId: ALICE, routePolyline: 'abc' })));
  });
  it('cannot create an event for another organizer', async () => {
    await assertFails(db(env, ALICE).doc('events/e4').set(sortie({ organizerId: BOB })));
  });
  it('banned member and anonymous cannot create', async () => {
    await assertFails(db(env, CARL).doc('events/e5').set(sortie({ organizerId: CARL })));
    await assertFails(db(env, null).doc('events/e5').set(sortie()));
  });
  it('demo account seeds demo_ events of demo organizers', async () => {
    await assertSucceeds(db(env, DEMO).doc('events/demo_event_1').set(sortie({ organizerId: 'demo_friend_1' })));
    await assertFails(db(env, DEMO).doc('events/other').set(sortie({ organizerId: 'demo_friend_1' })));
  });
});

describe('events: list queries (app shapes)', () => {
  it('visibility == PUBLIC', async () => {
    await assertSucceeds(db(env, ALICE).collection('events').where('visibility', '==', 'PUBLIC').get());
  });
  it('RISK: groupIds array-contains-any [my groups] (users.groupIds contains them) succeeds', async () => {
    const snap = await assertSucceeds(db(env, ALICE).collection('events').where('groupIds', 'array-contains-any', ['g1', 'g3']).get());
    if (snap.size !== 2) throw new Error(`expected 2 group events, got ${snap.size}`);
  });
  it('array-contains-any with a single group (chunk of 1)', async () => {
    await assertSucceeds(db(env, ALICE).collection('events').where('groupIds', 'array-contains-any', ['g1']).get());
  });
  it('array-contains-any including a group I am not in is refused', async () => {
    await assertFails(db(env, ALICE).collection('events').where('groupIds', 'array-contains-any', ['g1', 'g2']).get());
  });
  it('organizerId == me', async () => {
    await assertSucceeds(db(env, ALICE).collection('events').where('organizerId', '==', ALICE).get());
  });
  it('participantIds array-contains me', async () => {
    await assertSucceeds(db(env, ALICE).collection('events').where('participantIds', 'array-contains', ALICE).get());
  });
  it('unconstrained query: refused for a member, allowed for the admin', async () => {
    await assertFails(db(env, ALICE).collection('events').get());
    await assertSucceeds(db(env, ADMIN).collection('events').get());
  });
  it('anonymous cannot list', async () => {
    await assertFails(db(env, null).collection('events').where('visibility', '==', 'PUBLIC').get());
  });
  it('banned member keeps reading', async () => {
    await assertSucceeds(db(env, CARL).collection('events').where('groupIds', 'array-contains-any', ['g1']).get());
  });
});

describe('events: get', () => {
  it('readable: public, my group, participant, organizer', async () => {
    const f = db(env, ALICE);
    for (const id of ['pub', 'grp1', 'grp13', 'part', 'mine']) await assertSucceeds(f.doc(`events/${id}`).get());
  });
  it('another group event is not readable', async () => {
    await assertFails(db(env, ALICE).doc('events/grp2').get());
  });
  it('missing document get is allowed (existence check)', async () => {
    await assertSucceeds(db(env, ALICE).doc('events/nope').get());
  });
});

describe('events: join / leave', () => {
  const join = (who, id) => db(env, who).doc(`events/${id}`).update({ participantIds: FV.arrayUnion(who), updatedAt: 2 });
  it('member joins within capacity and leaves', async () => {
    await assertSucceeds(join(ALICE, 'pub'));
    await assertSucceeds(db(env, ALICE).doc('events/pub').update({ participantIds: FV.arrayRemove(ALICE), updatedAt: 3 }));
  });
  it('full event: join refused', async () => {
    await assertFails(join(ALICE, 'full'));
  });
  it('cannot add someone else or change other fields while joining', async () => {
    await assertFails(db(env, ALICE).doc('events/pub').update({ participantIds: FV.arrayUnion(ALICE, ADMIN) }));
    await assertFails(db(env, ALICE).doc('events/pub').update({ participantIds: FV.arrayUnion(ALICE), capacity: 50 }));
    await assertFails(db(env, ALICE).doc('events/pub').update({ participantIds: FV.arrayRemove(BOB) }));
  });
  it('cannot join an event I cannot see', async () => {
    await assertFails(join(ALICE, 'grp2'));
  });
  it('banned member cannot join or leave', async () => {
    await assertFails(join(CARL, 'grp1'));
    await assertFails(db(env, CARL).doc('events/full').update({ participantIds: FV.arrayRemove(CARL) }));
  });
});

describe('events: organizer / admin moderation', () => {
  it('organizer cancels, starts and hides its event', async () => {
    const f = db(env, BOB);
    await assertSucceeds(f.doc('events/pub').update({ status: 'ONGOING', updatedAt: 2 }));
    await assertSucceeds(f.doc('events/pub').update({ status: 'CANCELLED', updatedAt: 3 }));
    await assertSucceeds(f.doc('events/pub').update({ hidden: true, updatedAt: 4 }));
  });
  it('organizer cannot hand the event to someone else or break the shape', async () => {
    await assertFails(db(env, BOB).doc('events/pub').update({ organizerId: ALICE }));
    await assertFails(db(env, BOB).doc('events/pub').update({ destination: null }));
  });
  it('another member cannot cancel or hide', async () => {
    await assertFails(db(env, ALICE).doc('events/pub').update({ status: 'CANCELLED', updatedAt: 2 }));
    await assertFails(db(env, ALICE).doc('events/pub').update({ hidden: true, updatedAt: 2 }));
  });
  it('admin cancels / hides any event', async () => {
    await assertSucceeds(db(env, ADMIN).doc('events/grp2').update({ status: 'CANCELLED', updatedAt: 2 }));
    await assertSucceeds(db(env, ADMIN).doc('events/grp2').update({ hidden: true, updatedAt: 3 }));
  });
  it('banned organizer cannot cancel or delete', async () => {
    await seed(env, (f) => f.doc(`users/${BOB}`).update({ banned: true }));
    await assertFails(db(env, BOB).doc('events/pub').update({ status: 'CANCELLED', updatedAt: 2 }));
    await assertFails(db(env, BOB).doc('events/pub').delete());
  });
  it('delete: organizer or admin only', async () => {
    await assertFails(db(env, ALICE).doc('events/pub').delete());
    await assertSucceeds(db(env, ALICE).doc('events/mine').delete());
    await assertSucceeds(db(env, ADMIN).doc('events/pub').delete());
  });
});
