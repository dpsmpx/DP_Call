# ADR-001: Формат SDP-строки

[Формат DPCALL1](../design/SDP_FORMAT.md) · [Доставка приглашений](002-relay-signaling.md) · [Текущая архитектура](../ARCHITECTURE.md)

**Статус:** Принято

## Решение

```
DPCALL1.<O|A>.<base64url(gzip(json(SdpPayload)))>
```

Подробности — в `docs/design/SDP_FORMAT.md`.
