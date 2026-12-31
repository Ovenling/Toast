"""Publish the verified signed APK as an immutable GitHub release."""

import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import subprocess
import time


def require(condition, message):
    if not condition:
        raise SystemExit(message)


def capture(*args):
    return subprocess.check_output(args, text=True).strip()


def digest(path):
    require(path.is_file() and not path.is_symlink() and path.stat().st_size,
            f"Missing, empty or invalid artifact: {path.name}")
    with path.open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()


def inputs():
    gradle = Path("app/build.gradle.kts").read_text()
    ids = re.findall(r'(?m)^[ \t]*applicationId = "([^"\n]+)"$', gradle)
    versions = re.findall(r'(?m)^[ \t]*versionName = "([^"\n]+)"$', gradle)
    codes = re.findall(r"(?m)^[ \t]*versionCode = ([0-9]+)$", gradle)
    require(ids == ["ing.ovenl.toast"], "Unexpected Toast application ID")
    require(len(versions) == 1 and re.fullmatch(r"(?:0|[1-9][0-9]*)(?:\.(?:0|[1-9][0-9]*)){2}", versions[0]),
            "Expected a stable three-part versionName in app/build.gradle.kts")
    require(len(codes) == 1 and not codes[0].startswith("0") and int(codes[0]) <= 2_100_000_000,
            "Expected a positive Android versionCode up to 2100000000")
    return versions[0], codes[0], capture("git", "rev-parse", "HEAD")


def plan():
    version, code, commit = inputs()
    tag = f"v{version}"
    require(os.environ["GITHUB_EVENT_NAME"] == "push" and os.environ["GITHUB_REF_NAME"] == tag
            and os.environ["GITHUB_REF"] == f"refs/tags/{tag}",
            f"Expected a push of the exact tag {tag}")
    require(capture("git", "rev-parse", "--verify", os.environ["GITHUB_SHA"] + "^{commit}") == commit,
            "The checked-out commit differs from the tag push")
    with open(os.environ["GITHUB_OUTPUT"], "a") as stream:
        print(f"version={version}", file=stream)
        print(f"code={code}", file=stream)
        print(f"commit={commit}", file=stream)


def release_assets(directory, version):
    apk_name = f"toast-{version}.apk"
    require(directory.is_dir() and not directory.is_symlink()
            and {path.name for path in directory.iterdir()} == {apk_name, "SHA256SUMS"},
            "Expected the signed Toast APK and SHA256SUMS")
    checksums = directory / "SHA256SUMS"
    checksum = digest(checksums)
    require(checksum == os.environ.get("RELEASE_SHA256"),
            "SHA256SUMS differs from the verified signing job")
    apk_digest = digest(directory / apk_name)
    require(checksums.read_bytes() == f"{apk_digest}  {apk_name}\n".encode(),
            "APK does not match SHA256SUMS")
    return {apk_name: f"sha256:{apk_digest}", checksums.name: f"sha256:{checksum}"}


def api(path, *args):
    return json.loads(capture("gh", "api", path, *args))


def verify_tag(repo, tag, commit):
    target = api(f"repos/{repo}/git/ref/tags/{tag}")["object"]
    while target["type"] == "tag":
        target = api(f"repos/{repo}/git/tags/{target['sha']}")["object"]
    require(target["type"] == "commit" and target["sha"] == commit,
            f"{tag} no longer refers to the built commit")


def find_release(repo, tag):
    pages = api(f"repos/{repo}/releases?per_page=100", "--paginate", "--slurp")
    matches = [release for page in pages for release in page if release["tag_name"] == tag]
    require(len(matches) <= 1, f"Found multiple releases for {tag}")
    return matches[0] if matches else None


# GitHub can acknowledge creation before the draft or attestation is readable.
RETRY_DELAYS = (2, 4, 8, 16, 30, 30, 30)


def wait_for_draft(repo, tag):
    for delay in (0, *RETRY_DELAYS):
        if delay:
            print(f"Waiting {delay}s for GitHub to list the {tag} draft", flush=True)
            time.sleep(delay)
        release = find_release(repo, tag)
        if release is not None:
            return release
    raise SystemExit(f"GitHub did not return the draft release for {tag}")


def verify_attestation(repo, tag):
    command = ["gh", "release", "verify", tag, "--repo", repo]
    for delay in (0, *RETRY_DELAYS):
        if delay:
            print(f"Waiting {delay}s for the {tag} release attestation", flush=True)
            time.sleep(delay)
        try:
            result = subprocess.run(command, check=True, stderr=subprocess.PIPE, text=True)
        except subprocess.CalledProcessError as error:
            message = (error.stderr or "").strip()
            if f"no attestations for tag {tag}" not in message:
                raise SystemExit(message or str(error)) from error
        else:
            if result.stderr:
                print(result.stderr, end="")
            return
    raise SystemExit(f"GitHub did not return a release attestation for {tag}")


def verify_assets(repo, release_id, expected):
    pages = api(f"repos/{repo}/releases/{release_id}/assets?per_page=100", "--paginate", "--slurp")
    found = set()
    for page in pages:
        for asset in page:
            name = asset["name"]
            require(asset["state"] == "uploaded" and name not in found
                    and name in expected and asset.get("digest") == expected[name],
                    f"Asset {name} on GitHub is unexpected or differs from the build")
            found.add(name)
    return expected.keys() - found


def publish(directory):
    version, _, commit = inputs()
    require(os.environ["COMMIT"] == commit, "The checkout differs from the prepared commit")
    require(os.environ["VERSION"] == version, "The APK version differs from the prepared version")
    repo = os.environ["GITHUB_REPOSITORY"]
    tag = f"v{version}"
    require(os.environ["GITHUB_EVENT_NAME"] == "push" and os.environ["GITHUB_REF_NAME"] == tag
            and os.environ["GITHUB_REF"] == f"refs/tags/{tag}",
            f"Publication requires a push of the exact tag {tag}")
    expected = release_assets(directory, version)
    verify_tag(repo, tag, commit)
    release = find_release(repo, tag)
    if release is None:
        subprocess.run(["gh", "release", "create", tag, "--repo", repo, "--verify-tag",
                        "--draft", "--generate-notes"], check=True)
        release = wait_for_draft(repo, tag)
    require(release["draft"] and not release["prerelease"], f"{tag} is not a stable release draft")
    release_id = release["id"]
    missing = verify_assets(repo, release_id, expected)
    if missing:
        subprocess.run(["gh", "release", "upload", tag, "--repo", repo,
                        *(str(directory / name) for name in sorted(missing))], check=True)

    # Publishing locks the tag and every asset. Recheck the draft before this step.
    draft = wait_for_draft(repo, tag)
    require(draft["id"] == release_id and draft["draft"] and not draft["prerelease"],
            f"The draft for {tag} changed during upload")
    require(not verify_assets(repo, release_id, expected), "Draft is missing release assets")
    verify_tag(repo, tag, commit)
    published = api(f"repos/{repo}/releases/{release_id}", "--method", "PATCH", "-F", "draft=false")
    require(published["id"] == release_id and published["tag_name"] == tag
            and published["immutable"] is True and not published["draft"],
            "GitHub did not return the expected immutable published release")
    verify_tag(repo, tag, commit)
    require(not verify_assets(repo, release_id, expected), "Published assets are incomplete")
    verify_attestation(repo, tag)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    commands = parser.add_subparsers(dest="command", required=True)
    commands.add_parser("plan")
    commands.add_parser("publish").add_argument("directory", type=Path)
    args = parser.parse_args()
    if args.command == "plan":
        plan()
    else:
        publish(args.directory)


if __name__ == "__main__":
    main()
