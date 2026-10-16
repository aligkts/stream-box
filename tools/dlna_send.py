#!/usr/bin/env python3
"""Minimal DLNA control point for testing the StreamBox cast receiver.

Standard library only. Examples:

    python3 tools/dlna_send.py discover
    python3 tools/dlna_send.py play https://example.com/video.m3u8 --title "Test"
    python3 tools/dlna_send.py info
    python3 tools/dlna_send.py pause
    python3 tools/dlna_send.py stop
    python3 tools/dlna_send.py info --location http://127.0.0.1:PORT/device.xml

On macOS, discovery needs Local Network permission for the terminal app; without it
sendto() fails with "No route to host". Use --location to test control without discovery.

Exit code is non-zero when no receiver is found or the receiver returns a UPnP fault.
"""
import argparse
import re
import socket
import sys
import time
import urllib.error
import urllib.request
from html import escape, unescape
from urllib.parse import urljoin

GROUP, PORT = "239.255.255.250", 1900
RENDERER = "urn:schemas-upnp-org:device:MediaRenderer:1"
AV_TRANSPORT = "urn:schemas-upnp-org:service:AVTransport:1"


def discover(timeout=5.0, name_filter="StreamBox"):
    """Returns [(location, friendly_name)] for renderers whose name contains name_filter."""
    request = (
        "M-SEARCH * HTTP/1.1\r\n"
        f"HOST: {GROUP}:{PORT}\r\n"
        'MAN: "ssdp:discover"\r\n'
        "MX: 1\r\n"
        f"ST: {RENDERER}\r\n\r\n"
    ).encode()
    sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM, socket.IPPROTO_UDP)
    sock.setsockopt(socket.IPPROTO_IP, socket.IP_MULTICAST_TTL, 2)
    sock.settimeout(0.5)
    locations = []
    deadline = time.time() + timeout
    # UDP can drop a search; send it twice, as control points usually do.
    sock.sendto(request, (GROUP, PORT))
    time.sleep(0.3)
    sock.sendto(request, (GROUP, PORT))
    while time.time() < deadline:
        try:
            data, _ = sock.recvfrom(4096)
        except socket.timeout:
            continue
        match = re.search(r"^location:\s*(\S+)", data.decode(errors="replace"), re.I | re.M)
        if match and match.group(1) not in locations:
            locations.append(match.group(1))
    sock.close()

    found = []
    for location in locations:
        try:
            xml = urllib.request.urlopen(location, timeout=3).read().decode(errors="replace")
        except OSError:
            continue
        name = re.search(r"<friendlyName>(.*?)</friendlyName>", xml, re.S)
        friendly = unescape(name.group(1)) if name else "?"
        if name_filter.lower() in friendly.lower():
            found.append((location, friendly, xml))
    return found


def control_url(location, xml):
    block = re.search(
        r"<service>(?:(?!</service>).)*?AVTransport:1(?:(?!</service>).)*?</service>", xml, re.S
    )
    path = re.search(r"<controlURL>(.*?)</controlURL>", block.group(0)).group(1)
    return urljoin(location, path)


def soap(url, action, arguments):
    body = (
        '<?xml version="1.0" encoding="utf-8"?>'
        '<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" '
        's:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/"><s:Body>'
        f'<u:{action} xmlns:u="{AV_TRANSPORT}">'
        + "".join(f"<{k}>{escape(str(v))}</{k}>" for k, v in arguments.items())
        + f"</u:{action}></s:Body></s:Envelope>"
    ).encode()
    request = urllib.request.Request(
        url,
        data=body,
        method="POST",
        headers={
            "Content-Type": 'text/xml; charset="utf-8"',
            "SOAPACTION": f'"{AV_TRANSPORT}#{action}"',
        },
    )
    try:
        return urllib.request.urlopen(request, timeout=5).read().decode(errors="replace")
    except urllib.error.HTTPError as error:
        text = error.read().decode(errors="replace")
        code = re.search(r"<errorCode>(\d+)</errorCode>", text)
        description = re.search(r"<errorDescription>(.*?)</errorDescription>", text, re.S)
        raise SystemExit(
            f"UPnP error {code.group(1) if code else error.code}: "
            f"{unescape(description.group(1)) if description else 'HTTP ' + str(error.code)}"
        )


def transport_state(url):
    reply = soap(url, "GetTransportInfo", {"InstanceID": 0})
    return re.search(r"<CurrentTransportState>(.*?)</CurrentTransportState>", reply).group(1)


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("command", choices=["discover", "play", "pause", "stop", "info"])
    parser.add_argument("url", nargs="?", help="media URL for 'play'")
    parser.add_argument("--title", default="")
    parser.add_argument("--name", default="StreamBox", help="friendly-name filter")
    parser.add_argument("--wait", type=float, default=20.0, help="seconds to wait for PLAYING")
    parser.add_argument(
        "--location",
        help="device description URL; skips multicast discovery (e.g. http://127.0.0.1:PORT/device.xml)",
    )
    args = parser.parse_args()

    if args.location:
        xml = urllib.request.urlopen(args.location, timeout=3).read().decode(errors="replace")
        name = re.search(r"<friendlyName>(.*?)</friendlyName>", xml, re.S)
        devices = [(args.location, unescape(name.group(1)) if name else "?", xml)]
    else:
        devices = discover(name_filter=args.name)
    if not devices:
        raise SystemExit("No receiver found. Is the Cast screen open and on the same network?")
    if args.command == "discover":
        for location, friendly, _ in devices:
            print(f"{friendly}\t{location}")
        return

    if len(devices) > 1:
        # Simulators on this Mac also advertise "StreamBox (Car)"; never guess which one is meant.
        for location, friendly, _ in devices:
            print(f"{friendly}\t{location}")
        raise SystemExit("Several receivers found. Pick one and pass it with --location.")
    location, friendly, xml = devices[0]
    url = control_url(location, xml)

    if args.command == "play":
        if not args.url:
            parser.error("play needs a URL")
        metadata = ""
        if args.title:
            metadata = (
                '<DIDL-Lite xmlns="urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/" '
                'xmlns:dc="http://purl.org/dc/elements/1.1/"><item id="0" parentID="-1" restricted="1">'
                f"<dc:title>{escape(args.title)}</dc:title></item></DIDL-Lite>"
            )
        soap(url, "SetAVTransportURI", {"InstanceID": 0, "CurrentURI": args.url, "CurrentURIMetaData": metadata})
        soap(url, "Play", {"InstanceID": 0, "Speed": 1})
        deadline = time.time() + args.wait
        state = transport_state(url)
        while state != "PLAYING" and time.time() < deadline:
            time.sleep(1)
            state = transport_state(url)
        print(state)
        if state != "PLAYING":
            sys.exit(2)
    elif args.command == "pause":
        soap(url, "Pause", {"InstanceID": 0})
        print(transport_state(url))
    elif args.command == "stop":
        soap(url, "Stop", {"InstanceID": 0})
        print(transport_state(url))
    else:
        print(transport_state(url))


if __name__ == "__main__":
    main()
