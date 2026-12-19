from urllib.parse import urlsplit

def http_url(text):
    if not isinstance(text,str) or len(text)>8192 or any(ord(c)<33 for c in text):
        raise ValueError('URL inválida.')
    try:u=urlsplit(text);port=u.port
    except ValueError:raise ValueError('URL inválida.') from None
    if u.scheme not in ('http','https') or not u.hostname or u.username or u.password or '\\' in text:
        raise ValueError('Somente links HTTP(S), sem credenciais.')
    return text  # Never decode/reconstruct query or fragment.

