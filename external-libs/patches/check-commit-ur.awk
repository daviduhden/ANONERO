#
# Copyright (c) 2026, David Uhden Collado
#
# Licensed under the Apache License, Version 2.0 (the "License");
# you may not use this file except in compliance with the License.
# You may obtain a copy of the License at
#
# http://www.apache.org/licenses/LICENSE-2.0
#
# Unless required by applicable law or agreed to in writing, software
# distributed under the License is distributed on an "AS IS" BASIS,
# WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
# See the License for the specific language governing permissions and
# limitations under the License.
#

# wallet2's original commit() has its own logging. Only the added UR
# function belongs to this patch. Its closing brace starts in column one.
/^std::string PendingTransactionImpl::commitUR\(/ {
    definitions++
    in_method = 1
}
in_method && /LOG_[[:alnum:]_]+|MERROR|MWARNING/ { diagnostic = 1 }
in_method && /^}[[:space:]]*$/ {
    in_method = 0
    complete++
}
END {
    if (definitions != 1 || complete != 1 || diagnostic) exit 1
}
