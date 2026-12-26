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

#pragma once

#include "wallet_light_rpc.h"
#include "rpc/core_rpc_server_commands_defs.h"
#include "wire/json/read.h"
#include "memwipe.h"
#include "storages/http_abstract_invoke.h"
#include <algorithm>
#include <chrono>
#include <ctime>
#include <iterator>
#include <functional>
#include <limits>
#include <stdexcept>

namespace tools {
namespace lws_client {
using Reader = wire::json_reader;

inline void require(bool valid) {
    if (!valid) throw std::invalid_argument("Invalid light wallet reply");
}

// Each schema maps directly into wallet2's existing response object. Unknown
// fields are skipped by the upstream reader. Never accept duplicate mapped keys.
struct Field {
    const char* name;
    std::function<void()> read;
    bool optional = false;
};

inline void object(Reader& in, std::initializer_list<Field> fields) {
    wire::reader::key_map keys[24]{};
    bool seen[24]{};
    require(fields.size() <= 24);
    size_t n = 0;
    for (const auto& field : fields) keys[n++].name = field.name;
    const bool check_status = std::none_of(fields.begin(), fields.end(),
        [](const Field& f){ return boost::string_ref(f.name) == "status"; });
    if (check_status) {
        require(n < 24);
        keys[n++].name = "status";
    }
    size_t state = in.start_object(), index = 0;
    while (in.key({keys, n}, state, index)) {
        require(index < n && !seen[index]);
        seen[index] = true;
        if (index == fields.size()) require(in.string() == "success");
        else fields.begin()[index].read();
    }
    in.end_object();
    for (size_t i = 0; i < fields.size(); ++i) require(seen[i] || fields.begin()[i].optional);
}

template<class F>
void array(Reader& in, size_t limit, F read) {
    in.start_array(0);
    size_t count = 0;
    while (!in.is_array_end(count)) {
        require(count++ < limit);
        read();
    }
    in.end_array();
}

inline uint32_t index32(Reader& in) {
    return wire::integer::cast_unsigned<uint32_t>(in.unsigned_integer());
}

inline cryptonote::subaddress_index recipient(Reader& in) {
    cryptonote::subaddress_index result{};
    object(in, {{"maj_i", [&]{ result.major = index32(in); }},
                {"min_i", [&]{ result.minor = index32(in); }}});
    return result;
}

inline uint64_t timestamp(Reader& in) {
    const auto text = in.string();
    require(text.size() == 20);
    std::tm utc{};
    const auto end = strptime(text.c_str(), "%Y-%m-%dT%H:%M:%SZ", &utc);
    require(end == text.c_str() + text.size());
    const auto seconds = timegm(&utc);
    char normalized[21]{};
    require(seconds >= 0 && std::strftime(normalized, sizeof(normalized), "%Y-%m-%dT%H:%M:%SZ", &utc) == 20 &&
            text == normalized);
    return static_cast<uint64_t>(seconds);
}

inline void decode(Reader& in, COMMAND_RPC_LOGIN::response& result) {
    object(in, {
        {"new_address", [&]{ result.new_address = in.boolean(); }},
        {"generated_locally", [&]{ in.boolean(); }},
        {"lookahead", [&]{
            const auto value = recipient(in);
            result.lookahead.maj_i = value.major;
            result.lookahead.min_i = value.minor;
        }},
        {"status", [&]{ require(in.string() == "success"); }, true}
    });
}

inline void decode(Reader& in, COMMAND_RPC_GET_ADDRESS_INFO::response& result) {
    object(in, {
        {"locked_funds", [&]{ result.locked_funds = in.safe_unsigned_integer(); }},
        {"total_received", [&]{ result.total_received = in.safe_unsigned_integer(); }},
        {"total_sent", [&]{ result.total_sent = in.safe_unsigned_integer(); }},
        {"blockchain_height", [&]{ result.blockchain_height = in.unsigned_integer(); }},
        {"start_height", [&]{ require(in.unsigned_integer() == 0); }},
        {"scanned_block_height", [&]{ result.scanned_block_height = in.unsigned_integer(); }},
        {"lookahead_fail", [&]{ require(in.unsigned_integer() == 0); }, true}
    });
    require(result.blockchain_height && result.scanned_block_height <= result.blockchain_height);
}

inline void decode(Reader& in, COMMAND_RPC_GET_ADDRESS_TXS::response& result) {
    auto transaction = [&] {
        COMMAND_RPC_GET_ADDRESS_TXS::transaction t{};
        auto spend = [&] {
            COMMAND_RPC_GET_ADDRESS_TXS::spent_output s{};
            object(in, {
                {"amount", [&]{ s.amount = in.safe_unsigned_integer(); }},
                {"key_image", [&]{ s.key_image = in.string(); }},
                {"tx_pub_key", [&]{ s.tx_pub_key = in.string(); }},
                {"out_index", [&]{ s.out_index = index32(in); }},
                {"mixin", [&]{ s.mixin = index32(in); }}
            });
            t.spent_outputs.push_back(std::move(s));
        };
        object(in, {
            {"id", [&]{ t.id = in.unsigned_integer(); }},
            {"hash", [&]{ t.hash = in.string(); }},
            {"timestamp", [&]{ t.timestamp = timestamp(in); }, true},
            {"height", [&]{ t.height = in.unsigned_integer(); }, true},
            {"total_received", [&]{ t.total_received = in.safe_unsigned_integer(); }},
            {"total_sent", [&]{ t.total_sent = in.safe_unsigned_integer(); }},
            {"fee", [&]{ t.fee = in.safe_unsigned_integer(); }},
            {"unlock_time", [&]{ t.unlock_time = in.unsigned_integer(); }},
            {"coinbase", [&]{ t.coinbase = in.boolean(); }},
            {"mempool", [&]{ t.mempool = in.boolean(); }},
            {"mixin", [&]{ t.mixin = index32(in); }},
            {"payment_id", [&]{ t.payment_id = in.string(); }, true},
            {"recipient", [&]{ t.recipient = recipient(in); }},
            {"spent_outputs", [&]{ array(in, 4096, spend); }, true}
        });
        require(t.mempool ? !t.height : t.height && t.timestamp);
        result.transactions.push_back(std::move(t));
    };
    object(in, {
        {"total_received", [&]{ result.total_received = in.safe_unsigned_integer(); }},
        {"blockchain_height", [&]{ result.blockchain_height = in.unsigned_integer(); }},
        {"start_height", [&]{ require(in.unsigned_integer() == 0); }},
        {"scanned_block_height", [&]{ result.scanned_block_height = in.unsigned_integer(); }},
        {"lookahead_fail", [&]{ require(in.unsigned_integer() == 0); }, true},
        {"transactions", [&]{ array(in, 16384, transaction); }, true}
    });
    require(result.blockchain_height && result.scanned_block_height <= result.blockchain_height &&
            (!result.total_received || !result.transactions.empty()));
}

inline void decode(Reader& in, COMMAND_RPC_GET_UNSPENT_OUTS::response& result) {
    auto output = [&] {
        COMMAND_RPC_GET_UNSPENT_OUTS::output o{};
        object(in, {
            {"amount", [&]{ o.amount = in.safe_unsigned_integer(); }},
            {"public_key", [&]{ o.public_key = in.string(); }},
            {"index", [&]{ o.index = index32(in); }},
            {"global_index", [&]{ o.global_index = in.unsigned_integer(); }},
            {"tx_hash", [&]{ o.tx_hash = in.string(); }},
            {"tx_pub_key", [&]{ o.tx_pub_key = in.string(); }},
            {"timestamp", [&]{ o.timestamp = timestamp(in); }},
            {"height", [&]{ o.height = in.unsigned_integer(); }},
            {"recipient", [&]{ o.recipient = recipient(in); }},
            {"rct", [&]{ o.rct = in.string(); }, true},
            {"spend_key_images", [&]{ array(in, 4096, [&]{ o.spend_key_images.push_back(in.string()); }); }, true}
        });
        result.outputs.push_back(std::move(o));
    };
    object(in, {
        {"amount", [&]{ result.amount = in.safe_unsigned_integer(); }},
        {"per_byte_fee", [&]{
            const auto fee = in.unsigned_integer();
            require(fee && fee <= UINT64_MAX / 1024);
            result.per_kb_fee = fee * 1024;
        }},
        {"fee_mask", [&]{ result.fee_mask = in.unsigned_integer(); }},
        {"fees", [&]{ array(in, 4, [&]{ result.fees.push_back(in.unsigned_integer()); }); }},
        {"lookahead_fail", [&]{ require(in.unsigned_integer() == 0); }, true},
        {"outputs", [&]{ array(in, 16384, output); }, true}
    });
    require(result.fee_mask && (!result.amount || !result.outputs.empty()));
}

inline void decode(Reader& in, COMMAND_RPC_GET_RANDOM_OUTS::response& result) {
    auto ring = [&] {
        COMMAND_RPC_GET_RANDOM_OUTS::amount_out group{};
        auto output = [&] {
            COMMAND_RPC_GET_RANDOM_OUTS::output o{};
            object(in, {
                {"global_index", [&]{ o.global_index = in.safe_unsigned_integer(); }},
                {"public_key", [&]{ o.public_key = in.string(); }},
                {"rct", [&]{ o.rct = in.string(); }}
            });
            group.outputs.push_back(std::move(o));
        };
        object(in, {
            {"amount", [&]{ group.amount = in.safe_unsigned_integer(); }},
            {"outputs", [&]{ array(in, 20, output); }}
        });
        result.amount_outs.push_back(std::move(group));
    };
    object(in, {{"amount_outs", [&]{ array(in, 150, ring); }}});
}

// This server needs only the locally signed transaction for relay.
struct Submission {
    std::string tx;
    BEGIN_KV_SERIALIZE_MAP()
        KV_SERIALIZE(tx)
    END_KV_SERIALIZE_MAP()
};

inline void decode(Reader& in, cryptonote::COMMAND_RPC_SUBMIT_RAW_TX::response& result) {
    object(in, {{"status", [&]{ result.status = in.string(); require(result.status == "OK"); }}});
}

inline void decode(Reader& in, COMMAND_RPC_IMPORT_WALLET_REQUEST::response& result) {
    object(in, {
        {"import_fee", [&]{ result.import_fee = in.safe_unsigned_integer(); }},
        {"status", [&]{ result.status = in.string(); }},
        {"new_request", [&]{ result.new_request = in.boolean(); }},
        {"request_fulfilled", [&]{ result.request_fulfilled = in.boolean(); }}
    });
    const char* expected = result.new_request ? "Accepted, waiting for approval" :
        (result.request_fulfilled ? "Approved" : "Waiting for Approval");
    require(result.import_fee == 0 && result.status == expected);
}

// A fixed scan window avoids sending the wallet's actual account and receive
// counters. Require coverage before advertising a connected session.
constexpr uint32_t accounts = 16;
constexpr uint32_t minors = 256;
struct Provision {
    std::string address, view_key;
    uint32_t n_maj = accounts, n_min = minors;
    bool get_all = true;
    BEGIN_KV_SERIALIZE_MAP()
        KV_SERIALIZE(address)
        KV_SERIALIZE(view_key)
        KV_SERIALIZE(n_maj)
        KV_SERIALIZE(n_min)
        KV_SERIALIZE(get_all)
    END_KV_SERIALIZE_MAP()
};

struct Coverage {
    bool covered[accounts]{};
    bool complete() const {
        return std::all_of(std::begin(covered), std::end(covered), [](bool value){ return value; });
    }
};

inline void decode(Reader& in, Coverage& result) {
    auto entry = [&] {
        uint32_t major = 0, end = 0;
        bool covered = false;
        auto range = [&] {
            uint32_t bounds[2]{};
            size_t n = 0;
            array(in, 2, [&]{ bounds[n++] = index32(in); });
            require(n == 2 && bounds[0] <= bounds[1]);
            if (bounds[0] <= end && bounds[1] >= end) {
                if (bounds[1] >= minors - 1) covered = true;
                else end = bounds[1] + 1;
            }
        };
        object(in, {
            {"key", [&]{ major = index32(in); }},
            {"value", [&]{ array(in, 4096, range); }}
        });
        if (major < accounts) result.covered[major] = covered;
    };
    object(in, {{"all_subaddrs", [&]{ array(in, 4096, entry); }, true}});
}

struct Wipe {
    std::string& value;
    ~Wipe() { if (!value.empty()) memwipe(&value[0], value.size()); }
};

template<class Client, class Request, class Response>
bool invoke(Client& client, const char* path,
            const Request& request, Response& result) {
    std::string body;
    Wipe cleanup{body};
    if (!epee::serialization::store_t_to_json(request, body)) return false;
    const epee::net_utils::http::http_response_info* reply = nullptr;
    epee::net_utils::http::fields_list headers{{"Content-Type", "application/json"}};
    if (!client.invoke(path, "POST", body, std::chrono::seconds(20), &reply, headers) ||
        !reply || reply->m_response_code != 200 || reply->m_body.size() > 8 * 1024 * 1024)
        return false;
    try {
        Reader in{std::string(reply->m_body)};
        Response parsed{};
        decode(in, parsed);
        in.check_complete();
        for (auto c : in.remaining()) require(c == ' ' || c == '\r' || c == '\n' || c == '\t');
        result = std::move(parsed);
        return true;
    } catch (const wire::exception&) {
        return false;
    } catch (const std::invalid_argument&) {
        return false;
    }
}
} // namespace lws_client
} // namespace tools
