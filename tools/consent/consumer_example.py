"""Example of a local application policy, chosen by the receiving application."""
from pathlib import Path

from az_consent import inspect


def apply_if_authorized(path: Path, editor, explicitly_authorized: bool = False):
    """
    editor is the receiving application's image-edit callback.
    This sample treats any matching universal signal as requiring review.
    """
    report = inspect(path)
    for layer in ("metadata", "watermark"):
        observation = report.get(layer) or {}
        policy = observation.get("consent") or {}
        if policy.get("explicit_authorization_required") and not explicitly_authorized:
            return {"status": "authorization_required", "detector_layer": layer}
    return {"status": "callback_executed", "result": editor(path)}
