"""Sign an APK with APK Signature Scheme v2 (enough for minSdk 24+).

Usage: python3 tools/sign_apk.py unsigned.apk signed.apk keystore.p12 password_file [alias]

The keystore and its password never go into this repo. The input must already be
zip-aligned (Gradle's unsigned release output is). v2 signing only inserts a block
before the central directory, so alignment is preserved.
"""
import hashlib
import struct
import sys

from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import padding, rsa
from cryptography.hazmat.primitives.serialization import pkcs12

CHUNK = 1024 * 1024
V2_ID = 0x7109871A
RSA_PKCS1_SHA256 = 0x0103
MAGIC = b"APK Sig Block 42"


def lp(b):  # uint32 length-prefixed
    return struct.pack("<I", len(b)) + b


def find_eocd(data):
    for i in range(len(data) - 22, max(-1, len(data) - 22 - 65536), -1):
        if data[i:i + 4] == b"PK\x05\x06":
            comment_len = struct.unpack_from("<H", data, i + 20)[0]
            if i + 22 + comment_len == len(data):
                return i
    raise ValueError("not a zip: no end-of-central-directory record")


def section_digest(parts):
    chunk_digests = []
    for part in parts:
        for off in range(0, len(part), CHUNK):
            chunk = part[off:off + CHUNK]
            chunk_digests.append(hashlib.sha256(b"\xa5" + struct.pack("<I", len(chunk)) + chunk).digest())
    return hashlib.sha256(b"\x5a" + struct.pack("<I", len(chunk_digests)) + b"".join(chunk_digests)).digest()


def sign(src, dst, ks_path, pw_path, alias="hanip"):
    data = open(src, "rb").read()
    eocd_off = find_eocd(data)
    cd_size, cd_off = struct.unpack_from("<II", data, eocd_off + 12)
    if cd_off + cd_size != eocd_off:
        raise ValueError("central directory is not directly before EOCD")
    if data[cd_off - 16:cd_off] == MAGIC:
        raise ValueError("APK already has a signing block")
    contents, cd, eocd = data[:cd_off], data[cd_off:eocd_off], data[eocd_off:]

    password = open(pw_path, "rb").read().strip()
    key, cert, _ = pkcs12.load_key_and_certificates(open(ks_path, "rb").read(), password)
    if not isinstance(key, rsa.RSAPrivateKey):
        raise ValueError("expected an RSA key")
    cert_der = cert.public_bytes(serialization.Encoding.DER)
    spki = key.public_key().public_bytes(serialization.Encoding.DER, serialization.PublicFormat.SubjectPublicKeyInfo)

    # For the digest, EOCD's central-directory offset points at the signing block,
    # which sits where the central directory starts now, so EOCD is used unchanged.
    digest = section_digest([contents, cd, eocd])

    digests = lp(lp(struct.pack("<I", RSA_PKCS1_SHA256) + lp(digest)))
    certs = lp(lp(cert_der))
    attrs = lp(b"")
    signed_data = digests + certs + attrs
    sig = key.sign(signed_data, padding.PKCS1v15(), hashes.SHA256())
    signer = lp(signed_data) + lp(lp(struct.pack("<I", RSA_PKCS1_SHA256) + lp(sig))) + lp(spki)
    v2_value = lp(lp(signer))

    pair = struct.pack("<I", V2_ID) + v2_value
    pairs = struct.pack("<Q", len(pair)) + pair
    block_size = len(pairs) + 8 + 16  # pairs + trailing size + magic
    block = struct.pack("<Q", block_size) + pairs + struct.pack("<Q", block_size) + MAGIC

    new_eocd = bytearray(eocd)
    struct.pack_into("<I", new_eocd, 16, cd_off + len(block))
    with open(dst, "wb") as f:
        f.write(contents + block + cd + bytes(new_eocd))
    print(f"signed {dst}: cert sha256 {hashlib.sha256(cert_der).hexdigest()}")


if __name__ == "__main__":
    if len(sys.argv) < 5:
        sys.exit(__doc__)
    sign(*sys.argv[1:6])
