# NRC edge gateway for a ROS 2 Jazzy robot. Build from the repository root:
#   docker build -t nrc-edge -f deploy/edge/Dockerfile services/edge-gateway
FROM ros:jazzy-ros-core
RUN apt-get update \
 && apt-get install -y --no-install-recommends python3-pip python3-pil \
      ros-jazzy-vision-msgs ros-jazzy-radar-msgs ros-jazzy-event-camera-py ros-jazzy-rosbag2 ros-jazzy-rosbag2-storage-mcap \
 && rm -rf /var/lib/apt/lists/*
COPY pyproject.toml /opt/nrc-edge/
COPY src /opt/nrc-edge/src
RUN pip install --no-cache-dir --break-system-packages /opt/nrc-edge
RUN useradd --system --create-home nrc
USER nrc
ENTRYPOINT ["/ros_entrypoint.sh", "nrc-edge"]
CMD ["live", "--help"]
