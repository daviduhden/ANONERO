/*
 * Copyright (c) 2026, David Uhden Collado
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 *
 */

#include "wallet2.h"
#include "lws_client.h"

// The CI container runs this executable with networking disabled. No wallet,
// credentials, native listener, or server is created.
namespace {
struct Reply {
    epee::net_utils::http::http_response_info response{};
    bool invoked = false;

    bool invoke(const char*, const char*, const std::string& body, std::chrono::milliseconds timeout,
                const epee::net_utils::http::http_response_info** result,
                const epee::net_utils::http::fields_list&) {
        invoked = true;
        *result = &response;
        return timeout.count() > 0 && body.find("generated_locally") != std::string::npos;
    }
};

template<class T>
bool parse(const std::string& body, T& result, int status = 200) {
    Reply reply;
    reply.response.m_response_code = status;
    reply.response.m_body = body;
    tools::COMMAND_RPC_LOGIN::request request;
    const bool success = tools::lws_client::invoke(reply, "/login", request, result);
    if (!reply.invoked) throw std::logic_error("Missing native request");
    return success;
}
}

int main() {
    using namespace tools;
    COMMAND_RPC_LOGIN::response login;
    const std::string valid = R"({"new_address":true,"generated_locally":false,"lookahead":{"maj_i":0,"min_i":0}})";
    if (!parse(valid, login) || !login.new_address || parse(valid, login, 403) ||
        parse(valid + "{}", login) || parse("{}", login) || parse(valid.substr(0, valid.size()-1), login) ||
        parse(R"({"new_address":false,"new_address":true,"generated_locally":false,"lookahead":{"maj_i":0,"min_i":0}})", login) ||
        parse(std::string(8 * 1024 * 1024 + 1, ' '), login) || !login.new_address) return 1;

    COMMAND_RPC_GET_ADDRESS_INFO::response info;
    if (!parse(R"({"locked_funds":"0","total_received":"9007199254740993","total_sent":"0","start_height":0,"blockchain_height":20,"scanned_block_height":19})", info) ||
        info.total_received != 9007199254740993ULL ||
        parse(R"({"locked_funds":"0","total_received":"18446744073709551616","total_sent":"0","start_height":0,"blockchain_height":20,"scanned_block_height":19})", info)) return 2;

    COMMAND_RPC_GET_UNSPENT_OUTS::response outputs;
    if (!parse(R"({"per_byte_fee":40,"fee_mask":1000,"amount":"0","fees":[40,80,160,320]})", outputs) ||
        outputs.per_kb_fee != 40960 || outputs.fees.size() != 4 ||
        parse(R"({"per_byte_fee":40,"fee_mask":1000,"amount":"1","fees":[40,80,160,320]})", outputs)) return 3;

    lws_client::Coverage coverage;
    if (!parse(R"({"all_subaddrs":[{"key":0,"value":[[0,255]]}]})", coverage) ||
        !coverage.covered[0] || coverage.complete() ||
        parse(R"({"all_subaddrs":[{"key":0,"value":[[5,4]]}]})", coverage)) return 4;

    COMMAND_RPC_GET_ADDRESS_TXS::response history;
    if (!parse(R"({"total_received":"0","start_height":0,"blockchain_height":20,"scanned_block_height":19})", history) ||
        parse(R"({"total_received":"1","start_height":0,"blockchain_height":20,"scanned_block_height":19})", history)) return 5;

    cryptonote::COMMAND_RPC_SUBMIT_RAW_TX::response submission;
    if (!parse(R"({"status":"OK"})", submission) || parse(R"({"status":"error"})", submission)) return 6;
    COMMAND_RPC_IMPORT_WALLET_REQUEST::response imported;
    if (!parse(R"({"import_fee":"0","status":"Approved","new_request":false,"request_fulfilled":true})", imported) ||
        !imported.request_fulfilled ||
        !parse(R"({"import_fee":"0","status":"Accepted, waiting for approval","new_request":true,"request_fulfilled":false})", imported) ||
        imported.request_fulfilled ||
        parse(R"({"import_fee":"0","status":"Waiting for Approval","new_request":false,"request_fulfilled":true})", imported)) return 7;
    // Protocol decoding only. Wallet ownership and point checks run separately in wallet2.
    if (!parse(R"({"total_received":"7","start_height":0,"blockchain_height":20,"scanned_block_height":19,
        "transactions":[{"id":1,"hash":"synthetic","timestamp":"2026-01-02T03:04:05Z",
        "height":10,"total_received":"7","total_sent":"0","fee":"1","unlock_time":0,
        "coinbase":false,"mempool":false,"mixin":15,"recipient":{"maj_i":1,"min_i":2}}]})", history) ||
        history.transactions.size() != 1 || history.transactions.front().recipient.minor != 2) return 8;
    if (!parse(R"({"per_byte_fee":40,"fee_mask":1000,"amount":"7","fees":[40,80,160,320],
        "outputs":[{"amount":"7","public_key":"synthetic","index":1,"global_index":12,
        "tx_hash":"synthetic","tx_pub_key":"synthetic","timestamp":"2026-01-02T03:04:05Z",
        "height":10,"recipient":{"maj_i":1,"min_i":2}}]})", outputs) ||
        outputs.outputs.size() != 1 || outputs.outputs.front().amount != 7) return 9;
    COMMAND_RPC_GET_RANDOM_OUTS::response rings;
    if (!parse(R"({"amount_outs":[{"amount":"0","outputs":[{"global_index":"12",
        "public_key":"synthetic","rct":"synthetic"}]}]})", rings) ||
        rings.amount_outs.size() != 1 || rings.amount_outs.front().outputs.size() != 1 ||
        rings.amount_outs.front().outputs.front().global_index != 12 ||
        parse(R"({"amount_outs":[{"amount":"0","outputs":[{"global_index":12,
        "public_key":"synthetic","rct":"synthetic"}]}]})", rings)) return 10;
    return 0;
}
