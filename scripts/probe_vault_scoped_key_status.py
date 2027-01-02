#!/usr/bin/env python3
"""Scoped current-key validity; never accept expired or revoked actual signer.
GnuPG KEYEXPIRED can describe a different subkey in the same certificate.
Require explicit matching timestamps for every such warning."""
import time
from probe_vault_publisher import FPR, gpg

def key_records(output):
    records = []
    for line in output.splitlines():
        fields = line.split(":")
        if fields[0] in ("pub", "sub"):
            if len(fields) < 12:
                raise ValueError("Key listing shape")
            records.append({"kind":fields[0],"validity":fields[1],"created":int(fields[5]),
                            "expires":int(fields[6] or 0),"capabilities":fields[11]})
        elif fields[0] == "fpr" and records and "fingerprint" not in records[-1]:
            if len(fields) <= 9 or not FPR.fullmatch(fields[9]):
                raise ValueError("Key listing fingerprint")
            records[-1]["fingerprint"] = fields[9]
    if not records or any("fingerprint" not in k for k in records):
        raise ValueError("Incomplete key listing")
    return records

def evaluate(records, status, exit_code, signer, primary, now):
    parents=[k for k in records if k["kind"]=="pub"]
    matches=[k for k in records if k["fingerprint"]==signer]
    if len(parents)!=1 or parents[0]["fingerprint"]!=primary or len(matches)!=1:
        raise ValueError("Scoped key mismatch")
    parent, actual=parents[0],matches[0]
    def live(k):
        return (k["validity"] not in ("r","e","i","d") and
                0 < k["created"] <= now and (k["expires"]==0 or k["expires"]>now) and
                "D" not in k["capabilities"])
    active=live(parent) and live(actual) and "s" in actual["capabilities"]
    codes=[x[0] for x in status]
    forbidden={"BADSIG","ERRSIG","REVKEYSIG","KEYREVOKED","EXPSIG","SIGEXPIRED",
               "EXPKEYSIG","NO_PUBKEY","NODATA","FAILURE","ERROR"}
    valid=[x for x in status if x[0]=="VALIDSIG"]
    good=[x for x in status if x[0]=="GOODSIG"]
    scoped=(len(valid)==1 and len(valid[0])>=11 and valid[0][1]==signer and valid[0][10]==primary)
    strong=scoped and valid[0][8] in ("8","9","10")
    signed_at=int(valid[0][3]) if scoped else 0
    sig_expires=int(valid[0][4]) if scoped else 0
    signature_time=(max(parent["created"],actual["created"])<=signed_at<=now and
                    (not sig_expires or sig_expires>now))
    # Do not suppress an unknown KEYEXPIRED, nor any actual signer/primary expiry.
    unrelated={k["expires"] for k in records if k["kind"]=="sub" and
               k["fingerprint"] not in (signer,primary) and 0<k["expires"]<=now and
               k["expires"] not in (parent["expires"],actual["expires"])}
    warnings=[x for x in status if x[0]=="KEYEXPIRED"]
    unrelated_only=all(len(x)==2 and x[1].isdigit() and int(x[1]) in unrelated for x in warnings)
    accepted=(exit_code==0 and active and strong and signature_time and len(good)==1 and
              not forbidden.intersection(codes) and unrelated_only)
    return {"signature_verified":bool(accepted),"scoped_validsig_observed":bool(scoped),
            "strong_hash":bool(strong),"gpg_exit":exit_code,"status_codes":codes,
            "signer_currently_valid":bool(active),"signature_time_valid":bool(signature_time),
            "unrelated_expiry_warnings_only":unrelated_only,
            "expiry_warning_timestamps":[x[1] for x in warnings if len(x)==2],
            "signer":signer,"primary":primary,"certificate_keys":records}

def verify_scoped(home, signature, artifact, signer, primary):
    listed=gpg(home,["--with-colons","--fingerprint","--fingerprint","--list-keys"])
    if listed.returncode:
        raise ValueError("Certificate listing failed")
    records=key_records(listed.stdout)
    verified=gpg(home,["--verify",str(signature),str(artifact)])
    status=[line.split()[1:] for line in verified.stdout.splitlines() if line.startswith("[GNUPG:] ")]
    return evaluate(records,status,verified.returncode,signer,primary,int(time.time()))

def self_test():
    primary="A"*40; signer="B"*40; old="C"*40
    keys=[{"kind":"pub","fingerprint":primary,"validity":"-","created":10,"expires":0,"capabilities":"cS"},
          {"kind":"sub","fingerprint":signer,"validity":"-","created":20,"expires":500,"capabilities":"s"},
          {"kind":"sub","fingerprint":old,"validity":"e","created":15,"expires":80,"capabilities":"s"}]
    status=[["GOODSIG",signer[-16:]],["VALIDSIG",signer,"date","50","0","4","0","1","8","00",primary],["KEYEXPIRED","80"]]
    def ok(ks,st,rc=0): return evaluate(ks,st,rc,signer,primary,100)["signature_verified"]
    assert ok(keys,status)
    assert not ok(keys,status+[["KEYEXPIRED","81"]])
    assert not ok(keys,status+[["EXPKEYSIG",signer]])
    assert not ok(keys,status+[["REVKEYSIG",signer]])
    assert not ok(keys,status,1)
    assert not ok([keys[0],{**keys[1],"expires":80},keys[2]],status)
    assert not ok([{**keys[0],"validity":"r"},*keys[1:]],status)
    assert not ok(keys,[x for x in status if x[0]!="GOODSIG"])
    assert not ok(keys,[status[0],status[1][:8]+["2"]+status[1][9:],status[2]])
    return 9
