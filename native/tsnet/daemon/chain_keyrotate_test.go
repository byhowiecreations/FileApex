package main

import (
	"crypto/ed25519"
	"crypto/rand"
	"crypto/x509"
	"encoding/base64"
	"strings"
	"testing"
)

type edDev struct {
	id   string
	priv ed25519.PrivateKey
	key  string
}

func newEdDev(t *testing.T, id string) edDev {
	t.Helper()
	pub, priv, err := ed25519.GenerateKey(rand.Reader)
	if err != nil {
		t.Fatal(err)
	}
	der, err := x509.MarshalPKIXPublicKey(pub)
	if err != nil {
		t.Fatal(err)
	}
	return edDev{id: id, priv: priv, key: base64.StdEncoding.EncodeToString(der)}
}

func (d edDev) record(state chainState, kind recordKind, subject, subjectKey, reason, next string) chainRecord {
	r := chainRecord{
		Seq: state.Seq + 1, ParentHash: state.Head, Kind: kind, Actor: d.id, ActorKey: d.key,
		Subject: subject, SubjectKey: subjectKey, Reason: reason, NextKeyHash: next,
	}
	r.Signature = base64.StdEncoding.EncodeToString(ed25519.Sign(d.priv, r.canonicalBytes()))
	return r
}

func (d tdev) keyRecord(state chainState, kind recordKind, subjectKey, reason, next string) chainRecord {
	return signRecord(d.priv, chainRecord{
		Seq: state.Seq + 1, ParentHash: state.Head, Kind: kind, Actor: d.id, ActorKey: d.key,
		Subject: d.id, SubjectKey: subjectKey, Reason: reason, NextKeyHash: next,
	})
}

func TestKeyCommitIsSetOnceAndARotationMustRevealTheCommittedKey(t *testing.T) {
	a := newTDev(t, "a")
	s := startChain(t, a)
	next := newEdDev(t, "a")
	s = mustApply(t, s, a.keyRecord(s, kindKeyCommit, "", reasonKeyCommit, keyPin(next.key)))
	if s.Members["a"].NextKeyHash != keyPin(next.key) {
		t.Fatal("the commitment was not stored")
	}
	mustRefuse(t, s, a.keyRecord(s, kindKeyCommit, "", reasonKeyCommit, keyPin(newEdDev(t, "a").key)), "a second commitment")
	thief := newEdDev(t, "a")
	mustRefuse(t, s, a.keyRecord(s, kindKeyRotate, thief.key, reasonKeyRotate, keyPin(newEdDev(t, "a").key)), "a key that was not committed")
	after := newEdDev(t, "a")
	s = mustApply(t, s, a.keyRecord(s, kindKeyRotate, next.key, reasonKeyRotate, keyPin(after.key)))
	if s.Members["a"].Key != next.key || s.Members["a"].NextKeyHash != keyPin(after.key) {
		t.Fatalf("the rotation did not take: %+v", s.Members["a"])
	}
}

func TestAfterARotationTheNewEd25519KeySignsAndTheOldKeyDoesNot(t *testing.T) {
	a := newTDev(t, "a")
	s := startChain(t, a)
	next := newEdDev(t, "a")
	s = mustApply(t, s, a.keyRecord(s, kindKeyRotate, next.key, reasonKeyRotate, keyPin(newEdDev(t, "a").key)))
	pinned := next.record(s, kindTLSPin, "a", next.key, reasonTLSPin, "")
	pinned.TLSPin = pinOf('c')
	pinned.Signature = base64.StdEncoding.EncodeToString(ed25519.Sign(next.priv, pinned.canonicalBytes()))
	s = mustApply(t, s, pinned)
	mustRefuse(t, s, signRecord(a.priv, chainRecord{Seq: s.Seq + 1, ParentHash: s.Head, Kind: kindTLSPin, Actor: "a", ActorKey: a.key, Subject: "a", TLSPin: pinOf('d'), Reason: reasonTLSPin}), "the retired key")
}

func TestRotationRulesMatchTheAppsRefusals(t *testing.T) {
	a := newTDev(t, "a")
	b := newTDev(t, "b")
	s := twoMembers(t, a, b)
	next := newEdDev(t, "a")
	mustRefuse(t, s, a.keyRecord(s, kindKeyRotate, next.key, reasonKeyRotate, ""), "no next key hash")
	mustRefuse(t, s, a.keyRecord(s, kindKeyRotate, "not-a-key", reasonKeyRotate, pinOf('e')), "not a key")
	mustRefuse(t, s, a.keyRecord(s, kindKeyRotate, next.key, reasonKeyRotate, keyPin(next.key)), "the same key committed again")
	other := signRecord(a.priv, chainRecord{Seq: s.Seq + 1, ParentHash: s.Head, Kind: kindKeyRotate, Actor: "a", ActorKey: a.key, Subject: "b", SubjectKey: next.key, Reason: reasonKeyRotate, NextKeyHash: pinOf('f')})
	mustRefuse(t, s, other, "a member rotates only itself")
	rem := a.record(s, kindRemove, "b", b.key, "", reasonUserRemoved)
	s = mustApply(t, s, rem)
	mustRefuse(t, s, b.keyRecord(s, kindKeyCommit, "", reasonKeyCommit, pinOf('a')), "a removed member")
}

func TestOldKindsKeepTheirV1BytesAndTheNewOnesSignTheNextKeyHash(t *testing.T) {
	old := chainRecord{Seq: 2, ParentHash: strings.Repeat("p", 64), Kind: kindAdmit, Actor: "mac", ActorKey: "ak", Subject: "phone", SubjectKey: "sk", TLSPin: "pin", Reason: reasonPaired}
	if !strings.Contains(string(old.canonicalBytes()), "fileapex-membership-chain-v1") || strings.Contains(string(old.canonicalBytes()), "chain-v2") {
		t.Fatal("an old kind left the v1 format")
	}
	a := chainRecord{Seq: 3, ParentHash: "p", Kind: kindKeyRotate, Actor: "x", ActorKey: "k", Subject: "x", SubjectKey: "n", Reason: reasonKeyRotate, NextKeyHash: strings.Repeat("a", 64)}
	b := a
	b.NextKeyHash = strings.Repeat("b", 64)
	if string(a.canonicalBytes()) == string(b.canonicalBytes()) || !strings.Contains(string(a.canonicalBytes()), "fileapex-membership-chain-v2") {
		t.Fatal("the next key hash is not part of the signed bytes")
	}
}

func TestEd25519SignaturesVerifyAndForgeriesDoNot(t *testing.T) {
	a := newTDev(t, "a")
	s := startChain(t, a)
	e := newEdDev(t, "e")
	adm := a.record(s, kindAdmit, "e", e.key, "", reasonPaired)
	s = mustApply(t, s, adm)
	good := e.record(s, kindTLSPin, "e", e.key, reasonTLSPin, "")
	good.TLSPin = pinOf('c')
	good.Signature = base64.StdEncoding.EncodeToString(ed25519.Sign(e.priv, good.canonicalBytes()))
	mustApply(t, s, good)
	forged := good
	forged.TLSPin = pinOf('d')
	mustRefuse(t, s, forged, "a changed Ed25519 record")
}

func e2eeKey(n byte) string {
	raw := make([]byte, 32)
	for i := range raw {
		raw[i] = n + byte(i)
	}
	return base64.StdEncoding.EncodeToString(raw)
}

func (d tdev) e2eeRecord(state chainState, subject, key, reason, pin, next string) chainRecord {
	return signRecord(d.priv, chainRecord{
		Seq: state.Seq + 1, ParentHash: state.Head, Kind: kindE2eeKey, Actor: d.id, ActorKey: d.key,
		Subject: subject, SubjectKey: key, TLSPin: pin, Reason: reason, NextKeyHash: next,
	})
}

func TestAMemberPublishesItsOwnE2eeKeyAndItIsReplaced(t *testing.T) {
	a := newTDev(t, "a")
	b := newTDev(t, "b")
	s := twoMembers(t, a, b)
	s = mustApply(t, s, b.e2eeRecord(s, "b", e2eeKey(1), reasonE2eeKey, "", ""))
	if s.Members["b"].E2eeKey != e2eeKey(1) || s.Members["b"].Key != b.key || !s.Members["b"].Active {
		t.Fatalf("not stored: %+v", s.Members["b"])
	}
	s = mustApply(t, s, b.e2eeRecord(s, "b", e2eeKey(2), reasonE2eeKey, "", ""))
	if s.Members["b"].E2eeKey != e2eeKey(2) {
		t.Fatal("a later key must replace the earlier one")
	}
	mustRefuse(t, s, b.e2eeRecord(s, "b", e2eeKey(2), reasonE2eeKey, "", ""), "the same key again")
}

func TestE2eeKeyRulesMatchTheApp(t *testing.T) {
	a := newTDev(t, "a")
	b := newTDev(t, "b")
	s := twoMembers(t, a, b)
	mustRefuse(t, s, a.e2eeRecord(s, "b", e2eeKey(3), reasonE2eeKey, "", ""), "another member's key")
	mustRefuse(t, s, b.e2eeRecord(s, "b", "not base64!", reasonE2eeKey, "", ""), "not base64")
	mustRefuse(t, s, b.e2eeRecord(s, "b", base64.StdEncoding.EncodeToString(make([]byte, 31)), reasonE2eeKey, "", ""), "31 bytes")
	mustRefuse(t, s, b.e2eeRecord(s, "b", e2eeKey(3), reasonTLSPin, "", ""), "wrong reason")
	mustRefuse(t, s, b.e2eeRecord(s, "b", e2eeKey(3), reasonE2eeKey, pinOf('a'), ""), "a pin")
	mustRefuse(t, s, b.e2eeRecord(s, "b", e2eeKey(3), reasonE2eeKey, "", pinOf('a')), "a next key hash")
	s = mustApply(t, s, a.record(s, kindRemove, "b", b.key, "", reasonUserRemoved))
	mustRefuse(t, s, b.e2eeRecord(s, "b", e2eeKey(3), reasonE2eeKey, "", ""), "a removed member")
}

func TestTheChainKeyRotatingKeepsTheE2eeKey(t *testing.T) {
	a := newTDev(t, "a")
	s := startChain(t, a)
	s = mustApply(t, s, a.e2eeRecord(s, "a", e2eeKey(4), reasonE2eeKey, "", ""))
	next := newEdDev(t, "a")
	s = mustApply(t, s, a.keyRecord(s, kindKeyRotate, next.key, reasonKeyRotate, keyPin(newEdDev(t, "a").key)))
	if s.Members["a"].E2eeKey != e2eeKey(4) {
		t.Fatal("the E2EE key was lost on a chain key rotation")
	}
}
