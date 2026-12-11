"""Security boundary placeholders only.

Authentication, token policy and ownership enforcement are NOT implemented in
this scaffold (blocked on C-10 / F.12 token-policy decision). Identity must
always come from a valid server session, never from a client user_id (§10).
"""
