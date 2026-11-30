"""Register/unregister an RFCOMM service in the Windows Bluetooth SDP database.

Python's socket module can listen on RFCOMM but cannot advertise a service UUID.
Android's createRfcommSocketToServiceRecord(uuid) looks the channel up via SDP,
so we call WSASetServiceW ourselves (what PyBluez does in C).
"""
import ctypes
import uuid as uuidlib
from ctypes import wintypes

AF_BTH = 32
BTHPROTO_RFCOMM = 3
SOCK_STREAM = 1
NS_BTH = 16
RNRSERVICE_REGISTER = 0
RNRSERVICE_DELETE = 2


class GUID(ctypes.Structure):
    _fields_ = [("Data1", ctypes.c_ulong), ("Data2", ctypes.c_ushort),
                ("Data3", ctypes.c_ushort), ("Data4", ctypes.c_ubyte * 8)]


class SOCKADDR_BTH(ctypes.Structure):
    _pack_ = 1
    _fields_ = [("addressFamily", ctypes.c_ushort), ("btAddr", ctypes.c_ulonglong),
                ("serviceClassId", GUID), ("port", ctypes.c_ulong)]


class SOCKET_ADDRESS(ctypes.Structure):
    _fields_ = [("lpSockaddr", ctypes.c_void_p), ("iSockaddrLength", ctypes.c_int)]


class CSADDR_INFO(ctypes.Structure):
    _fields_ = [("LocalAddr", SOCKET_ADDRESS), ("RemoteAddr", SOCKET_ADDRESS),
                ("iSocketType", ctypes.c_int), ("iProtocol", ctypes.c_int)]


class WSAQUERYSETW(ctypes.Structure):
    _fields_ = [
        ("dwSize", wintypes.DWORD),
        ("lpszServiceInstanceName", wintypes.LPWSTR),
        ("lpServiceClassId", ctypes.POINTER(GUID)),
        ("lpVersion", ctypes.c_void_p),
        ("lpszComment", wintypes.LPWSTR),
        ("dwNameSpace", wintypes.DWORD),
        ("lpNSProviderId", ctypes.c_void_p),
        ("lpszContext", wintypes.LPWSTR),
        ("dwNumberOfProtocols", wintypes.DWORD),
        ("lpafpProtocols", ctypes.c_void_p),
        ("lpszQueryString", wintypes.LPWSTR),
        ("dwNumberOfCsAddrs", wintypes.DWORD),
        ("lpcsaBuffer", ctypes.POINTER(CSADDR_INFO)),
        ("dwOutputFlags", wintypes.DWORD),
        ("lpBlob", ctypes.c_void_p),
    ]


_ws2 = ctypes.WinDLL("ws2_32", use_last_error=True)
_ws2.WSASetServiceW.argtypes = [ctypes.POINTER(WSAQUERYSETW), ctypes.c_int, wintypes.DWORD]
_ws2.WSASetServiceW.restype = ctypes.c_int
_ws2.WSAGetLastError.restype = ctypes.c_int


class SdpRecord:
    def __init__(self, name, service_uuid, local_addr, channel, comment="SideDeck Hub sensors"):
        self._guid = GUID.from_buffer_copy(uuidlib.UUID(service_uuid).bytes_le)
        self._sa = SOCKADDR_BTH()
        self._sa.addressFamily = AF_BTH
        self._sa.btAddr = int(local_addr.replace(":", ""), 16)
        self._sa.port = channel
        self._csa = CSADDR_INFO()
        self._csa.LocalAddr.lpSockaddr = ctypes.addressof(self._sa)
        self._csa.LocalAddr.iSockaddrLength = ctypes.sizeof(self._sa)
        self._csa.iSocketType = SOCK_STREAM
        self._csa.iProtocol = BTHPROTO_RFCOMM
        self._name = ctypes.create_unicode_buffer(name)
        self._comment = ctypes.create_unicode_buffer(comment)
        self._qs = WSAQUERYSETW()
        self._qs.dwSize = ctypes.sizeof(WSAQUERYSETW)
        self._qs.lpszServiceInstanceName = ctypes.cast(self._name, wintypes.LPWSTR)
        self._qs.lpServiceClassId = ctypes.pointer(self._guid)
        self._qs.lpszComment = ctypes.cast(self._comment, wintypes.LPWSTR)
        self._qs.dwNameSpace = NS_BTH
        self._qs.dwNumberOfCsAddrs = 1
        self._qs.lpcsaBuffer = ctypes.pointer(self._csa)
        self.registered = False

    def register(self):
        if _ws2.WSASetServiceW(ctypes.byref(self._qs), RNRSERVICE_REGISTER, 0) != 0:
            raise OSError(_ws2.WSAGetLastError(), "WSASetService(REGISTER) falhou")
        self.registered = True

    def unregister(self):
        if self.registered:
            _ws2.WSASetServiceW(ctypes.byref(self._qs), RNRSERVICE_DELETE, 0)
            self.registered = False


# ---------------------------------------------------------------- the local radio
class BLUETOOTH_FIND_RADIO_PARAMS(ctypes.Structure):
    _fields_ = [("dwSize", wintypes.DWORD)]


class BLUETOOTH_RADIO_INFO(ctypes.Structure):
    _fields_ = [("dwSize", wintypes.DWORD), ("address", ctypes.c_ulonglong), ("szName", wintypes.WCHAR * 248),
                ("ulClassofDevice", wintypes.ULONG), ("lmpSubversion", wintypes.USHORT),
                ("manufacturer", wintypes.USHORT)]


try:
    _bt = ctypes.WinDLL("bluetoothapis")
    _bt.BluetoothFindFirstRadio.argtypes = [ctypes.POINTER(BLUETOOTH_FIND_RADIO_PARAMS), ctypes.POINTER(wintypes.HANDLE)]
    _bt.BluetoothFindFirstRadio.restype = wintypes.HANDLE
    _bt.BluetoothFindRadioClose.argtypes = [wintypes.HANDLE]
    _bt.BluetoothGetRadioInfo.argtypes = [wintypes.HANDLE, ctypes.POINTER(BLUETOOTH_RADIO_INFO)]
    _bt.BluetoothGetRadioInfo.restype = wintypes.DWORD
    _bt.BluetoothIsConnectable.argtypes = [wintypes.HANDLE]
    _bt.BluetoothIsConnectable.restype = wintypes.BOOL
except (OSError, AttributeError):
    _bt = None
_k32 = ctypes.WinDLL("kernel32")
_k32.CloseHandle.argtypes = [wintypes.HANDLE]


def radio_state():
    """(address, connectable) of the PC's Bluetooth radio, or None when there is none or it is off.
    Watched by the server: when the radio comes back or changes (turned off and on, a driver
    reset, a dongle plugged in again) the listening service has to be opened again."""
    if _bt is None:
        return None
    params = BLUETOOTH_FIND_RADIO_PARAMS(ctypes.sizeof(BLUETOOTH_FIND_RADIO_PARAMS))
    radio = wintypes.HANDLE()
    find = _bt.BluetoothFindFirstRadio(ctypes.byref(params), ctypes.byref(radio))
    if not find:
        return None
    try:
        info = BLUETOOTH_RADIO_INFO()
        info.dwSize = ctypes.sizeof(info)
        addr = info.address if _bt.BluetoothGetRadioInfo(radio, ctypes.byref(info)) == 0 else 0
        return addr, bool(_bt.BluetoothIsConnectable(radio))
    finally:
        _k32.CloseHandle(radio)
        _bt.BluetoothFindRadioClose(find)
