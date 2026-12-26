import { Component } from "react";

// A shell React boundary cannot catch errors in a remote's separate React root.
export default class MfeBoundary extends Component {
  state = { failed: false, revision: 0 };

  static getDerivedStateFromError() { return { failed: true }; }

  render() {
    if (this.state.failed) {
      return (
        <div role="alert" style={{ border: "1px solid var(--wb-n200, #d0d0d0)", borderRadius: 8, padding: 18 }}>
          <h3 style={{ marginTop: 0, color: "var(--wb-navy, #1a3a5c)" }}>This module could not be displayed</h3>
          <p>You can reload this module or continue using the other workbench modules.</p>
          <button type="button" onClick={() => this.setState(state => ({ failed: false, revision: state.revision + 1 }))}
            style={{ padding: "7px 12px", borderRadius: 6, cursor: "pointer" }}>Reload module</button>
        </div>
      );
    }
    return <div key={this.state.revision}>{this.props.children}</div>;
  }
}
