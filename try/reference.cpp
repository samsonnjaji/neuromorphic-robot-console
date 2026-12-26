// Draws raw events with Prophesee's own frame generator.
#include <fstream>
#include <iterator>
#include <vector>
#include <opencv2/imgcodecs.hpp>
#include "metavision/sdk/base/events/event_cd.h"
#include "metavision/sdk/core/algorithms/base_frame_generation_algorithm.h"
int main(int, char **argv) {
    static_assert(sizeof(Metavision::EventCD) == 16);
    std::ifstream in(argv[1], std::ios::binary); std::vector<char> raw((std::istreambuf_iterator<char>(in)), {});
    auto *events = reinterpret_cast<Metavision::EventCD *>(raw.data()); cv::Mat frame(720, 1280, CV_8UC3);
    Metavision::BaseFrameGenerationAlgorithm::generate_frame_from_events(events, events + raw.size() / 16, frame, 33000);
    cv::imwrite(argv[2], frame);
}
