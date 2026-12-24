# llama.cpp asks the graphics driver for extensions that have long been part of Vulkan itself. A driver that has them only as part
# of Vulkan, and doesn't list them as extensions, then refuses to start. This leaves out the ones the driver doesn't list.
set(file "ggml/src/ggml-vulkan/ggml-vulkan.cpp")
file(READ "${file}" code)
set(before "        device_create_info\n            .setFlags(vk::DeviceCreateFlags())\n")
set(added "        {
            const auto listed = device->physical_device.enumerateDeviceExtensionProperties();
            device_extensions.erase(std::remove_if(device_extensions.begin(), device_extensions.end(), [&](const char * name) {
                return std::none_of(listed.begin(), listed.end(), [&](const vk::ExtensionProperties & e) { return strcmp(e.extensionName, name) == 0; });
            }), device_extensions.end());
        }
")
string(FIND "${code}" "${added}" done)
if(NOT done EQUAL -1)
    return()
endif()
string(FIND "${code}" "${before}" at)
if(at EQUAL -1)
    message(FATAL_ERROR "llama.cpp has changed: look at patch-llama.cmake again")
endif()
string(REPLACE "${before}" "${added}${before}" code "${code}")
file(WRITE "${file}" "${code}")
