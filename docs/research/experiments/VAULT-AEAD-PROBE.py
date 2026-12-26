"""Research only: existing AESGCM API with disposable synthetic keys/data."""
import json
import os
import cryptography
from cryptography.exceptions import InvalidTag
from cryptography.hazmat.primitives.ciphers.aead import AESGCM


def encrypt(key, data, aad):
    nonce = os.urandom(12)
    return nonce + AESGCM(key).encrypt(nonce, data, aad)


def decrypt(key, blob, aad):
    return AESGCM(key).decrypt(blob[:12], blob[12:], aad)


def main():
    device = AESGCM.generate_key(bit_length=256)
    recovery = AESGCM.generate_key(bit_length=256)
    vault = AESGCM.generate_key(bit_length=256)
    wrong = AESGCM.generate_key(bit_length=256)
    context = b'fixture-vault-key-v1'
    device_wrap = encrypt(device, vault, context)
    recovery_wrap = encrypt(recovery, vault, context)
    assert decrypt(device, device_wrap, context) == vault
    assert decrypt(recovery, recovery_wrap, context) == vault
    new_device = AESGCM.generate_key(bit_length=256)
    recovered = decrypt(recovery, recovery_wrap, context)
    assert decrypt(new_device, encrypt(new_device, recovered, context), context) == vault
    aad = b'fixture-object-version-1'
    old = encrypt(vault, b'old fixture', aad)
    current = encrypt(vault, b'new fixture', aad)
    assert decrypt(vault, current, aad) == b'new fixture'
    cases = [
        (wrong, recovery_wrap, context),
        (new_device, device_wrap, context),
        (recovery, recovery_wrap, b'other-vault'),
        (vault, current, b'other-object'),
        (vault, current[:-1], aad),
        (vault, current + b'x', aad),
        (vault, bytes([current[0] ^ 1]) + current[1:], aad),
        (vault, current[:12] + bytes([current[12] ^ 1]) + current[13:], aad),
    ]
    for key, blob, data in cases:
        try:
            decrypt(key, blob, data)
        except InvalidTag:
            pass
        else:
            raise AssertionError('unexpected authentication success')
    # Authentic old ciphertext remains authentic; AEAD alone gives no freshness.
    assert decrypt(vault, old, aad) == b'old fixture'
    assert decrypt(vault, current, aad) == decrypt(vault, current, aad)
    print(json.dumps({'cryptography': cryptography.__version__, 'positive_checks': 4,
                      'invalid_tag_cases': len(cases), 'authentic_old_ciphertext_accepted': True,
                      'replay_accepted': True}, sort_keys=True))


if __name__ == '__main__':
    main()
