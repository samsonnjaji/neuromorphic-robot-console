"""Command-line entry point: live ROS 2 telemetry, ROS 2 capture, and MCAP inspection and ingestion."""

from __future__ import annotations

import argparse
import json
import logging
import os
import sys
import threading
from pathlib import Path
from typing import Sequence

from .api_client import NrcApiClient, NrcApiError
from .black_box import BlackBox
from .dataset import DatasetOptions, convert
from .identity import load_identity, pairing_link, print_qr
from .ingest import NrcMcapIngestor
from .mcap_inspector import McapInspector, McapValidationError
from .nearby import NearbyServer, pairing_code
from .ros2_capture import (
    DEFAULT_MAX_CACHE_SIZE_BYTES,
    Ros2BagRecorder,
    Ros2CaptureError,
    Ros2RecordOptions,
)
from .ros2_live import (
    TOPICS,
    Ros2LiveError,
    Ros2LiveOptions,
    TelemetryPublisher,
    run_live,
    validate_live_options,
)

SCENARIOS = ("CLEAR", "HEAVY_RAIN", "SNOW", "FOG", "LOW_LIGHT", "DUST_SMOKE")
DATA_ORIGINS = ("PHYSICAL_SENSOR", "SIMULATED", "DATASET", "UNKNOWN")


def _add_ingest_options(command: argparse.ArgumentParser) -> None:
    command.add_argument(
        "--api-url",
        default=os.getenv("NRC_API_BASE_URL", "http://127.0.0.1:8080"),
    )
    command.add_argument("--timeout-seconds", type=float, default=60.0)
    command.add_argument("--robot-id", required=True)
    command.add_argument("--source-id")
    command.add_argument(
        "--scenario",
        choices=SCENARIOS,
        help="required when creating a new experiment; omit with --experiment-id",
    )
    command.add_argument(
        "--data-origin",
        choices=DATA_ORIGINS,
        default="UNKNOWN",
        help="source provenance; defaults to UNKNOWN rather than assuming physical data",
    )
    command.add_argument("--experiment-id")
    command.add_argument("--experiment-name")
    command.add_argument("--description", default="")
    command.add_argument("--model-identifier", default="not-evaluated")
    command.add_argument("--model-version", default="not-evaluated")


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(
        prog="nrc-edge",
        description="Stream a robot to NRC, capture and ingest recordings, or convert datasets. Always read-only.",
    )
    commands = parser.add_subparsers(dest="command", required=True)

    inspect_command = commands.add_parser(
        "inspect", help="validate an MCAP file and print its provenance summary"
    )
    inspect_command.add_argument("file", type=Path)

    ingest_command = commands.add_parser(
        "ingest", help="register a recording and upload the MCAP plus manifest"
    )
    ingest_command.add_argument("file", type=Path)
    _add_ingest_options(ingest_command)

    capture_command = commands.add_parser(
        "ros2-capture",
        help="record an explicit ROS 2 topic allowlist to MCAP, then ingest it into NRC",
    )
    capture_command.add_argument(
        "--topics",
        nargs="+",
        required=True,
        help="explicit absolute ROS 2 topic allowlist; wildcard/all-topic capture is not supported",
    )
    capture_command.add_argument(
        "--output",
        type=Path,
        required=True,
        help="new output directory for the rosbag2 MCAP recording; it must not already exist",
    )
    capture_command.add_argument(
        "--duration-seconds",
        type=float,
        help="stop and finalize capture after this duration; otherwise press Ctrl+C",
    )
    capture_command.add_argument(
        "--max-cache-size-bytes",
        type=int,
        default=DEFAULT_MAX_CACHE_SIZE_BYTES,
        help="rosbag2 per-buffer cache bound in bytes (default 64 MiB; double buffering may use up to twice this)",
    )
    capture_command.add_argument(
        "--qos-profile-overrides-path",
        type=Path,
        help="optional ROS 2 QoS override YAML file",
    )
    capture_command.add_argument(
        "--use-sim-time",
        action="store_true",
        help="use ROS simulation time from /clock; recording waits for the first clock message",
    )
    capture_command.add_argument(
        "--ros2-executable",
        default="ros2",
        help="ROS 2 CLI executable (default: ros2)",
    )
    _add_ingest_options(capture_command)

    live_command = commands.add_parser(
        "live", help="stream live telemetry from ROS 2 topics to an NRC server, or to apps on the same Wi-Fi"
    )
    destination = live_command.add_mutually_exclusive_group()
    destination.add_argument(
        "--api-url", default=os.getenv("NRC_API_BASE_URL", "http://127.0.0.1:8080")
    )
    destination.add_argument(
        "--nearby", action="store_true", help="share with NRC apps on the same network; needs no server"
    )
    live_command.add_argument("--robot-id", required=True)
    live_command.add_argument("--rate-hz", type=float, default=10.0, help="snapshots per second (default 10)")
    live_command.add_argument(
        "--scan-yaw-degrees",
        type=float,
        default=0.0,
        help="how far the LiDAR is turned to the left of the robot's forward direction",
    )
    for source, (message_type, feeds) in TOPICS.items():
        live_command.add_argument(f"--{source}-topic", metavar="TOPIC", help=f"{feeds} ({message_type})")
    nearby_command = commands.add_parser(
        "nearby",
        help="share robots without ROS 2 with NRC apps on the same network; your program posts their telemetry here",
    )
    dataset_command = commands.add_parser(
        "dataset", help="turn recorded pictures, such as a DSEC, ACDC or K-Radar sequence, into a mission for the app"
    )
    dataset_command.add_argument("folder", type=Path, help="the pictures of one camera of one sequence, in order of their names")
    dataset_command.add_argument("--condition", required=True, choices=SCENARIOS, help="the weather or light of the sequence")
    dataset_command.add_argument("--output", type=Path, required=True, help="new mission file, for example fog.nrc.jsonl")
    dataset_command.add_argument("--name", help="mission name in the app (default: the folder and the condition)")
    dataset_command.add_argument("--pictures-per-second", type=float, default=10.0, help="when there is no --timestamps file (default 10)")
    dataset_command.add_argument("--timestamps", type=Path, help="one time in microseconds for each picture")
    dataset_command.add_argument("--events", type=Path, help="event camera file of DSEC or M3ED (.h5)")
    dataset_command.add_argument("--detections", type=Path, help="results of the tested model in COCO format (.json)")
    dataset_command.add_argument("--labels", type=Path, help="the dataset's correct answers: COCO (.json) or DSEC tracks (.npy)")
    dataset_command.add_argument("--model", help="name and version of the tested model")
    dataset_command.add_argument("--confidence", type=float, default=0.5, help="ignore results below this score (default 0.5)")
    dataset_command.add_argument(
        "--other-camera", action="append", default=[], metavar="NAME=FOLDER", help="pictures of one more camera, for example Left=cam-left; repeat for more"
    )
    dataset_command.add_argument("--lidar", type=Path, help="folder with one LiDAR point cloud (.npy) for each picture: rows of metres ahead, to the left and up")
    dataset_command.add_argument("--radar", type=Path, help="folder with one radar point cloud (.npy) for each picture, as K-Radar has them")
    dataset_command.add_argument("--frames", type=Path, help="K-Radar's info_label folder; it says which files were recorded together")
    for command in (live_command, nearby_command):
        command.add_argument(
            "--black-box",
            type=Path,
            metavar="FOLDER",
            help="save the 30 seconds before and 10 seconds after an emergency stop or other alert here; keeps the newest 20",
        )
    return parser


def _share_nearby(robot_id: str | None, black_box: BlackBox | None) -> NearbyServer:
    code = pairing_code()
    identity = load_identity()
    server = NearbyServer(code, robot_id, black_box=black_box, identity=identity)
    print(f"In the NRC app, choose Find robots on this Wi-Fi. Pairing code: {code}", flush=True)
    link = pairing_link(code, server.port, identity.fingerprint, robot_id) if identity else None
    # A log file has no use for a picture, and would keep the code in one more place.
    if link and sys.stdout.isatty():
        print_qr(link)
    return server


def _run_nearby(arguments: argparse.Namespace) -> int:
    black_box = BlackBox(arguments.black_box) if arguments.black_box else None
    server = _share_nearby(None, black_box)
    print(f"Post telemetry to http://127.0.0.1:{server.port}/api/v1/robots/ROBOT_ID/telemetry with that code as the token.", flush=True)
    try:
        threading.Event().wait()
    except KeyboardInterrupt:
        server.close()
        if black_box:
            black_box.close()
    return 0


def _run_live(arguments: argparse.Namespace) -> int:
    topics = {
        source: topic
        for source in TOPICS
        if (topic := getattr(arguments, source.replace("-", "_") + "_topic"))
    }
    options = Ros2LiveOptions(topics, arguments.rate_hz, arguments.scan_yaw_degrees)
    validate_live_options(options)
    logging.basicConfig(level=logging.INFO, format="nrc-edge: %(message)s")
    black_box = BlackBox(arguments.black_box) if arguments.black_box else None
    if arguments.nearby:
        publisher = _share_nearby(arguments.robot_id, black_box)
    else:
        publisher = TelemetryPublisher(arguments.api_url, arguments.robot_id, os.getenv("NRC_API_TOKEN") or None)
    if black_box is None:
        run_live(options, publisher)
        return 0
    try:
        run_live(options, publisher, lambda payload: black_box.add(arguments.robot_id, payload))
    finally:
        black_box.close()
    return 0


def _convert_dataset(arguments: argparse.Namespace) -> int:
    cameras = dict(item.partition("=")[::2] for item in arguments.other_camera)
    if len(cameras) > 4 or not all(name and folder for name, folder in cameras.items()):
        raise ValueError("--other-camera needs NAME=FOLDER, for example Left=cam-left, at most four times")
    name = arguments.name or f"{arguments.folder.name}, {arguments.condition.lower().replace('_', ' ')}"
    header = convert(
        DatasetOptions(
            folder=arguments.folder, output=arguments.output, condition=arguments.condition, name=name,
            pictures_per_second=arguments.pictures_per_second, timestamps=arguments.timestamps, events=arguments.events,
            detections=arguments.detections, labels=arguments.labels, model=arguments.model, confidence=arguments.confidence,
            other_cameras={name: Path(folder) for name, folder in cameras.items()}, radar=arguments.radar, lidar=arguments.lidar, frames=arguments.frames,
        )
    )  # fmt: skip
    found = f", {len(header['marks'])} mistakes" if "marks" in header else ""
    print(f"Saved {arguments.output}: {header['frameCount']} pictures{found}. Open it in the NRC app with Missions, Import a file.")
    return 0


def _capture_ros2(arguments: argparse.Namespace) -> int:
    if arguments.experiment_id is None and arguments.scenario is None:
        raise ValueError("--scenario is required when creating a new experiment")
    if arguments.experiment_id is not None and arguments.scenario is not None:
        raise ValueError("omit --scenario with --experiment-id; the existing experiment owns it")

    source_id_base = (arguments.source_id or arguments.robot_id).strip()
    if not source_id_base or len(source_id_base) > 255:
        raise ValueError("source-id must contain between 1 and 255 characters")

    options = Ros2RecordOptions(
        topics=tuple(arguments.topics),
        output_directory=arguments.output,
        max_cache_size_bytes=arguments.max_cache_size_bytes,
        qos_profile_overrides_path=arguments.qos_profile_overrides_path,
        use_sim_time=arguments.use_sim_time,
        ros2_executable=arguments.ros2_executable,
    )
    mcap_files = Ros2BagRecorder().record(
        options,
        duration_seconds=arguments.duration_seconds,
    )

    api = NrcApiClient(
        arguments.api_url,
        timeout_seconds=arguments.timeout_seconds,
        token=os.getenv("NRC_API_TOKEN") or None,
    )
    ingestor = NrcMcapIngestor(api)
    experiment_id = arguments.experiment_id
    ingestions: list[dict[str, object]] = []

    for index, mcap_file in enumerate(mcap_files):
        source_id = source_id_base
        if len(mcap_files) > 1:
            source_id = f"{source_id_base[:240]}-segment-{index + 1:03d}"
        scenario = arguments.scenario if experiment_id is None else None
        result = ingestor.ingest(
            file_path=mcap_file,
            robot_id=arguments.robot_id,
            source_id=source_id,
            scenario=scenario,
            data_origin=arguments.data_origin,
            experiment_id=experiment_id,
            experiment_name=arguments.experiment_name,
            description=arguments.description,
            model_identifier=arguments.model_identifier,
            model_version=arguments.model_version,
        )
        experiment_id = result.experiment_id
        ingestions.append(result.to_dict())

    print(
        json.dumps(
            {
                "captureDirectory": str(arguments.output.expanduser().resolve()),
                "topicAllowlist": arguments.topics,
                "mcapFiles": [str(path) for path in mcap_files],
                "experimentId": experiment_id,
                "ingestions": ingestions,
            },
            indent=2,
            sort_keys=True,
        )
    )
    return 0


def main(argv: Sequence[str] | None = None) -> int:
    parser = build_parser()
    arguments = parser.parse_args(argv)

    try:
        if arguments.command == "inspect":
            result = McapInspector().inspect(arguments.file)
            print(json.dumps(result.summary(), indent=2, sort_keys=True))
            return 0

        if arguments.command == "live":
            return _run_live(arguments)

        if arguments.command == "nearby":
            return _run_nearby(arguments)

        if arguments.command == "dataset":
            return _convert_dataset(arguments)

        if arguments.command == "ros2-capture":
            return _capture_ros2(arguments)

        api = NrcApiClient(
            arguments.api_url,
            timeout_seconds=arguments.timeout_seconds,
            token=os.getenv("NRC_API_TOKEN") or None,
        )
        result = NrcMcapIngestor(api).ingest(
            file_path=arguments.file,
            robot_id=arguments.robot_id,
            source_id=arguments.source_id,
            scenario=arguments.scenario,
            data_origin=arguments.data_origin,
            experiment_id=arguments.experiment_id,
            experiment_name=arguments.experiment_name,
            description=arguments.description,
            model_identifier=arguments.model_identifier,
            model_version=arguments.model_version,
        )
        print(json.dumps(result.to_dict(), indent=2, sort_keys=True))
        return 0
    except (
        McapValidationError,
        NrcApiError,
        Ros2CaptureError,
        Ros2LiveError,
        ImportError,
        KeyError,
        OSError,
        ValueError,
    ) as failure:
        print(f"nrc-edge: {failure}", file=sys.stderr)
        return 2


if __name__ == "__main__":
    raise SystemExit(main())
