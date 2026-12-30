"""Asks the VNC server of the second screen for a size, as a viewer does when its window opens."""

import socket
import struct
import sys

port, width, height = map(int, sys.argv[1:])
server = socket.create_connection(("127.0.0.1", port), 3)


def read(count):
    data = b""
    while len(data) < count:
        received = server.recv(count - len(data))
        if not received:
            raise SystemExit("The VNC server closed the connection")
        data += received
    return data


def read_number(format):
    return struct.unpack(format, read(struct.calcsize(format)))[0]


protocol_version = b"RFB 003.008\n"
read(len(protocol_version))
server.sendall(protocol_version)
read(read_number(">B"))
no_password = 1
server.sendall(bytes([no_password]))
if read_number(">I"):
    raise SystemExit("The VNC server refused the login")
shared = 1
server.sendall(bytes([shared]))
old_width = read_number(">H")
old_height = read_number(">H")
pixel_format_length = 16
read(pixel_format_length)
read(read_number(">I"))
set_encodings = 2
screen_size_encoding = -308
server.sendall(struct.pack(">BxHi", set_encodings, 1, screen_size_encoding))
request_pixels = 3
server.sendall(struct.pack(">BBHHHH", request_pixels, 0, 0, 0, old_width, old_height))
set_screen_size = 251
screen_count = 1 if width else 0
server.sendall(struct.pack(">BxHHBx", set_screen_size, width, height, screen_count))
if screen_count:
    server.sendall(struct.pack(">IHHHHI", 0, 0, 0, width, height, 0))
server.settimeout(1)
try:
    server.recv(65536)
except socket.timeout:
    pass
print(f"asked for {width}x{height}, was {old_width}x{old_height}")
