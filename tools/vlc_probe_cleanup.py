"""Cleanup shared by standalone simulator probes; failures must fail the runner."""
def cleanup_probe(sim, udid, bundle, launched, network_up, server):
    try:
        if launched:
            stopped = sim("terminate", udid, bundle, check=False)
            if stopped.returncode != 0:
                raise RuntimeError(f"Probe termination failed (exit={stopped.returncode}); cleanup unconfirmed")
            print("Standalone probe termination exit=0; simulator is released.", flush=True)
    finally:
        network_up.set()
        try:
            server.shutdown()
        finally:
            server.server_close()
