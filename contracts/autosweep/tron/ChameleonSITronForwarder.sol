// SPDX-License-Identifier: MIT
pragma solidity ^0.8.26;

/// @title ChameleonSITronForwarder — one Tron deposit address, one fixed
/// destination. Original minimal implementation of the
/// fixed-destination forwarder pattern for TVM.
/// UNAUDITED: Nile testnet first, audit before mainnet value.
///
/// Anyone may trigger a sweep; funds can only ever go to the
/// immutable `destination`. A compromised relayer/server can waste
/// its own energy/bandwidth, it cannot redirect collections.
///
/// There is deliberately no receive() hook: plain TRX transfers
/// credit this account whether or not code exists here yet, and
/// payment detection is off-chain (account/transfer observation),
/// so a Tron forwarder can be shown to a payer before deployment
/// and deployed at sweep time.
interface ITRC20Minimal {
    function balanceOf(address account) external view returns (uint256);
    function transfer(address to, uint256 amount) external returns (bool);
}

contract ChameleonSITronForwarder {
    address public immutable destination;
    uint256 private _lock;

    event SweptNative(address indexed destination, uint256 amount);
    event SweptToken(address indexed token, address indexed destination, uint256 amount);
    event Swept(address indexed token, address indexed destination, uint256 amount);

    error ZeroDestination();
    error BurnDestination();
    error TransferFailed();
    error Reentrant();

    constructor(address destination_) {
        if (destination_ == address(0)) revert ZeroDestination();
        if (destination_ == 0x000000000000000000000000000000000000dEaD) {
            revert BurnDestination();
        }
        destination = destination_;
    }

    /// @notice Unified entry point: collect(address(0)) sweeps TRX,
    /// collect(token) sweeps that TRC-20. Same selector as EVM.
    function collect(address token) external {
        if (token == address(0)) {
            _sweepNative();
        } else {
            _sweepToken(token);
        }
    }

    function sweepNative() external {
        _sweepNative();
    }

    function sweepToken(address token) external {
        _sweepToken(token);
    }

    function _sweepNative() internal {
        uint256 amount = address(this).balance;
        // Idempotent: sweeping an empty forwarder succeeds as a
        // no-op, so a relayer race never records a failed task for
        // work already done.
        if (amount == 0) return;
        if (_lock != 0) revert Reentrant();
        _lock = 1;
        (bool ok, ) = destination.call{value: amount}("");
        if (!ok) revert TransferFailed();
        _lock = 0;
        emit SweptNative(destination, amount);
        emit Swept(address(0), destination, amount);
    }

    function _sweepToken(address token) internal {
        // Lock BEFORE the first external call: balanceOf on a
        // hostile token is itself a re-entry point, and reading
        // the amount before locking lets a re-entrant sweep move
        // funds under a stale amount. The lock is released on the
        // empty no-op path; every revert path rolls it back.
        if (_lock != 0) revert Reentrant();
        _lock = 1;
        uint256 amount = ITRC20Minimal(token).balanceOf(address(this));
        if (amount == 0) {
            _lock = 0;
            return;
        }
        // Do not trust TRC-20 returndata: verify the effect instead.
        // After a successful transfer the forwarder must hold none
        // of the token; a token that moves nothing, or only part,
        // reverts and the balance stays here for investigation.
        // One bounded exception, as on EVM: share-based rebasing
        // tokens round the share amount down on a full-balance
        // transfer, leaving a few base units no transfer can move.
        // A residual of at most 2 base units, or at most one
        // millionth of the amount swept, is accepted as dust for
        // the next payment instead of locking the balance forever.
        (bool ok, ) = token.call(
            abi.encodeWithSelector(ITRC20Minimal.transfer.selector, destination, amount)
        );
        if (!ok) revert TransferFailed();
        uint256 residual = ITRC20Minimal(token).balanceOf(address(this));
        if (residual > 2 && residual * 1_000_000 > amount) {
            revert TransferFailed();
        }
        _lock = 0;
        emit SweptToken(token, destination, amount);
        emit Swept(token, destination, amount);
    }
}

/// @notice CREATE2 factory: one forwarder per salt, all bound to the
/// same immutable destination chosen at factory deployment.
/// Changing the collection wallet means deploying a new factory.
///
/// There is no on-chain predict(): TVM CREATE2 addresses use a 0x41
/// preimage byte where EVM uses 0xff, so Solidity address prediction
/// would compute the wrong address here. The relayer predicts
/// off-chain and checks whether code exists at the predicted
/// address before deploying, which makes deployment idempotent at
/// the relayer level even though a duplicate CREATE2 reverts.
contract ChameleonSITronForwarderFactory {
    address public immutable destination;

    event ForwarderDeployed(
        address indexed forwarder, bytes32 indexed salt, uint256 initialNativeBalance
    );

    error ZeroDestination();
    error BurnDestination();

    constructor(address destination_) {
        if (destination_ == address(0)) revert ZeroDestination();
        if (destination_ == 0x000000000000000000000000000000000000dEaD) {
            revert BurnDestination();
        }
        destination = destination_;
    }

    function deploy(bytes32 salt) external returns (address forwarder) {
        forwarder = address(new ChameleonSITronForwarder{salt: salt}(destination));
        emit ForwarderDeployed(forwarder, salt, forwarder.balance);
    }
}
